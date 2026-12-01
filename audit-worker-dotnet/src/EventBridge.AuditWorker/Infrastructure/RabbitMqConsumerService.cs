using System.Text;
using EventBridge.AuditWorker.Services;
using Microsoft.Extensions.Options;
using RabbitMQ.Client;
using RabbitMQ.Client.Events;

namespace EventBridge.AuditWorker.Infrastructure;

public sealed class RabbitMqOptions
{
    public string HostName { get; set; } = "localhost";
    public int Port { get; set; } = 5672;
    public string UserName { get; set; } = "guest";
    public string Password { get; set; } = "guest";
    public string Exchange { get; set; } = "eventbridge.orders.exchange";
    public string Queue { get; set; } = "eventbridge.orders.audit.queue";
    public string RoutingKey { get; set; } = "order.created";
    public string DeadLetterExchange { get; set; } = "eventbridge.orders.dlx";
    public string DeadLetterQueue { get; set; } = "eventbridge.orders.audit.dlq";
    public string DeadLetterRoutingKey { get; set; } = "order.created.dlq";
    public int MaxRetryAttempts { get; set; } = 3;
}

public sealed class RabbitMqConsumerService(
    IServiceScopeFactory scopeFactory,
    IOptions<RabbitMqOptions> options,
    ILogger<RabbitMqConsumerService> logger) : BackgroundService
{
    private readonly RabbitMqOptions _options = options.Value;
    private IConnection? _connection;
    private IModel? _channel;

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        while (!stoppingToken.IsCancellationRequested)
        {
            try
            {
                ConnectAndConsume(stoppingToken);
                await Task.Delay(Timeout.Infinite, stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                logger.LogWarning(ex, "RabbitMQ connection failed. Retrying in 5 seconds...");
                Cleanup();
                await Task.Delay(TimeSpan.FromSeconds(5), stoppingToken);
            }
        }
    }

    private void ConnectAndConsume(CancellationToken stoppingToken)
    {
        var factory = new ConnectionFactory
        {
            HostName = _options.HostName,
            Port = _options.Port,
            UserName = _options.UserName,
            Password = _options.Password,
            DispatchConsumersAsync = true,
            AutomaticRecoveryEnabled = true
        };

        _connection = factory.CreateConnection();
        _channel = _connection.CreateModel();

        _channel.ExchangeDeclare(_options.Exchange, ExchangeType.Topic, durable: true, autoDelete: false);
        _channel.ExchangeDeclare(_options.DeadLetterExchange, ExchangeType.Direct, durable: true, autoDelete: false);

        var queueArgs = new Dictionary<string, object>
        {
            ["x-dead-letter-exchange"] = _options.DeadLetterExchange,
            ["x-dead-letter-routing-key"] = _options.DeadLetterRoutingKey
        };

        _channel.QueueDeclare(_options.Queue, durable: true, exclusive: false, autoDelete: false, arguments: queueArgs);
        _channel.QueueDeclare(_options.DeadLetterQueue, durable: true, exclusive: false, autoDelete: false);

        _channel.QueueBind(_options.Queue, _options.Exchange, _options.RoutingKey);
        _channel.QueueBind(_options.DeadLetterQueue, _options.DeadLetterExchange, _options.DeadLetterRoutingKey);

        _channel.BasicQos(prefetchSize: 0, prefetchCount: 10, global: false);

        var consumer = new AsyncEventingBasicConsumer(_channel);
        consumer.Received += async (_, ea) => await HandleMessageAsync(ea, stoppingToken);

        _channel.BasicConsume(queue: _options.Queue, autoAck: false, consumer: consumer);
        logger.LogInformation("RabbitMQ consumer started on queue {Queue}", _options.Queue);
    }

    private async Task HandleMessageAsync(BasicDeliverEventArgs ea, CancellationToken stoppingToken)
    {
        var payload = Encoding.UTF8.GetString(ea.Body.ToArray());
        var traceId = ExtractHeader(ea.BasicProperties, "X-Correlation-Id");

        for (var attempt = 1; attempt <= _options.MaxRetryAttempts; attempt++)
        {
            try
            {
                using var scope = scopeFactory.CreateScope();
                var processor = scope.ServiceProvider.GetRequiredService<IEventProcessor>();
                await processor.ProcessAsync(payload, stoppingToken);

                _channel?.BasicAck(ea.DeliveryTag, multiple: false);
                return;
            }
            catch (InvalidEventContractException ex)
            {
                logger.LogError(ex, "Invalid event contract; routing directly to DLQ. TraceId={TraceId}", traceId);
                await PersistDeadLetterAsync(payload, ex.Message, traceId, stoppingToken);
                _channel?.BasicNack(ea.DeliveryTag, multiple: false, requeue: false);
                return;
            }
            catch (Exception ex) when (attempt < _options.MaxRetryAttempts)
            {
                var delayMs = attempt * 300;
                logger.LogWarning(
                    ex,
                    "Transient error processing message (attempt {Attempt}/{Max}). Retrying in {Delay}ms...",
                    attempt, _options.MaxRetryAttempts, delayMs);
                await Task.Delay(delayMs, stoppingToken);
            }
            catch (Exception ex)
            {
                logger.LogError(
                    ex,
                    "Exhausted {Max} retry attempts; routing message to DLQ. TraceId={TraceId}",
                    _options.MaxRetryAttempts, traceId);
                await PersistDeadLetterAsync(payload, ex.Message, traceId, stoppingToken);
                _channel?.BasicNack(ea.DeliveryTag, multiple: false, requeue: false);
                return;
            }
        }
    }

    private async Task PersistDeadLetterAsync(
        string payload,
        string reason,
        string? traceId,
        CancellationToken stoppingToken)
    {
        try
        {
            using var scope = scopeFactory.CreateScope();
            var processor = scope.ServiceProvider.GetRequiredService<IEventProcessor>();
            await processor.RecordDeadLetterAsync(payload, reason, traceId, stoppingToken);
        }
        catch (Exception ex)
        {
            logger.LogError(ex, "Failed to persist DeadLetterRecord in database.");
        }
    }

    private static string? ExtractHeader(IBasicProperties? properties, string key)
    {
        if (properties?.Headers is null || !properties.Headers.TryGetValue(key, out var raw))
            return null;

        return raw switch
        {
            byte[] bytes => Encoding.UTF8.GetString(bytes),
            string text => text,
            _ => raw?.ToString()
        };
    }

    private void Cleanup()
    {
        try { _channel?.Close(); } catch { /* ignore */ }
        try { _connection?.Close(); } catch { /* ignore */ }
        _channel?.Dispose();
        _connection?.Dispose();
        _channel = null;
        _connection = null;
    }

    public override void Dispose()
    {
        Cleanup();
        base.Dispose();
    }
}

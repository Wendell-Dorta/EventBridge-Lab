using System.Text.Json;
using EventBridge.AuditWorker.Contracts;
using EventBridge.AuditWorker.Domain;
using EventBridge.AuditWorker.Infrastructure;
using Microsoft.EntityFrameworkCore;
using Prometheus;

namespace EventBridge.AuditWorker.Services;

public sealed class OrderEventProcessor(
    AuditDbContext dbContext,
    ILogger<OrderEventProcessor> logger) : IEventProcessor
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true
    };

    public async Task<EventProcessingOutcome> ProcessAsync(string rawPayload, CancellationToken cancellationToken = default)
    {
        using var timer = AuditMetrics.ProcessingDurationSeconds.NewTimer();

        OrderCreatedEvent? evt;
        try
        {
            evt = JsonSerializer.Deserialize<OrderCreatedEvent>(rawPayload, JsonOptions);
        }
        catch (JsonException ex)
        {
            throw new InvalidEventContractException($"Malformed JSON payload: {ex.Message}", ex);
        }

        if (evt is null)
        {
            throw new InvalidEventContractException("Event payload deserialized to null.");
        }

        ValidateContract(evt);

        var alreadyProcessed = await dbContext.AuditRecords
            .AsNoTracking()
            .AnyAsync(x => x.EventId == evt.EventId, cancellationToken);

        if (alreadyProcessed)
        {
            AuditMetrics.EventsDuplicatedTotal.Inc();
            logger.LogWarning(
                "Duplicate event skipped. EventId={EventId} OrderId={OrderId} TraceId={TraceId}",
                evt.EventId, evt.OrderId, evt.TraceId);
            return EventProcessingOutcome.Duplicate;
        }

        var record = new AuditRecord
        {
            EventId = evt.EventId,
            OrderId = evt.OrderId,
            CustomerId = evt.CustomerId.Trim(),
            Amount = evt.Amount,
            Currency = evt.Currency.Trim().ToUpperInvariant(),
            EventType = evt.EventType,
            TraceId = string.IsNullOrWhiteSpace(evt.TraceId) ? evt.OrderId.ToString() : evt.TraceId,
            OccurredAt = evt.OccurredAt,
            ProcessedAt = DateTimeOffset.UtcNow
        };

        dbContext.AuditRecords.Add(record);
        try
        {
            await dbContext.SaveChangesAsync(cancellationToken);
        }
        catch (DbUpdateException ex) when (IsUniqueConstraintViolation(ex))
        {
            dbContext.Entry(record).State = EntityState.Detached;
            AuditMetrics.EventsDuplicatedTotal.Inc();
            logger.LogWarning(
                "Concurrent duplicate event skipped via unique index. EventId={EventId} OrderId={OrderId} TraceId={TraceId}",
                evt.EventId, evt.OrderId, evt.TraceId);
            return EventProcessingOutcome.Duplicate;
        }

        AuditMetrics.EventsProcessedTotal.Inc();
        logger.LogInformation(
            "Event audited successfully. EventId={EventId} OrderId={OrderId} Customer={Customer} Amount={Amount} {Currency} TraceId={TraceId}",
            evt.EventId, evt.OrderId, MaskId(record.CustomerId), evt.Amount, evt.Currency, record.TraceId);

        return EventProcessingOutcome.Processed;
    }

    private static bool IsUniqueConstraintViolation(DbUpdateException ex)
    {
        var message = $"{ex.Message} {ex.InnerException?.Message}";
        return message.Contains("23505", StringComparison.OrdinalIgnoreCase)
            || message.Contains("UNIQUE constraint failed", StringComparison.OrdinalIgnoreCase)
            || message.Contains("duplicate key", StringComparison.OrdinalIgnoreCase);
    }

    private static string MaskId(string value) =>
        value.Length <= 4 ? "***" : $"{value[..2]}***{value[^2..]}";

    public async Task RecordDeadLetterAsync(
        string rawPayload,
        string errorReason,
        string? traceId,
        CancellationToken cancellationToken = default)
    {
        var dlqEntry = new DeadLetterRecord
        {
            RawPayload = rawPayload,
            ErrorReason = errorReason.Length > 1000 ? errorReason[..1000] : errorReason,
            TraceId = traceId,
            FailedAt = DateTimeOffset.UtcNow
        };

        dbContext.DeadLetterRecords.Add(dlqEntry);
        await dbContext.SaveChangesAsync(cancellationToken);
        AuditMetrics.EventsDlqTotal.Inc();
    }

    private static void ValidateContract(OrderCreatedEvent evt)
    {
        if (evt.EventId == Guid.Empty)
            throw new InvalidEventContractException("eventId cannot be empty.");

        if (evt.OrderId == Guid.Empty)
            throw new InvalidEventContractException("orderId cannot be empty.");

        if (string.IsNullOrWhiteSpace(evt.CustomerId))
            throw new InvalidEventContractException("customerId is required.");

        if (evt.Amount <= 0)
            throw new InvalidEventContractException("amount must be greater than zero.");

        if (string.IsNullOrWhiteSpace(evt.Currency) || evt.Currency.Trim().Length != 3)
            throw new InvalidEventContractException("currency must be a valid 3-letter ISO code.");

        if (string.IsNullOrWhiteSpace(evt.EventType))
            throw new InvalidEventContractException("eventType is required.");
    }
}

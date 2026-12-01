namespace EventBridge.AuditWorker.Services;

public enum EventProcessingOutcome
{
    Processed,
    Duplicate
}

public sealed class InvalidEventContractException(string message, Exception? inner = null)
    : Exception(message, inner);

public interface IEventProcessor
{
    Task<EventProcessingOutcome> ProcessAsync(string rawPayload, CancellationToken cancellationToken = default);
    Task RecordDeadLetterAsync(string rawPayload, string errorReason, string? traceId, CancellationToken cancellationToken = default);
}

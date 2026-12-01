namespace EventBridge.AuditWorker.Domain;

public sealed class DeadLetterRecord
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public string RawPayload { get; set; } = string.Empty;
    public string ErrorReason { get; set; } = string.Empty;
    public string? TraceId { get; set; }
    public DateTimeOffset FailedAt { get; set; } = DateTimeOffset.UtcNow;
}

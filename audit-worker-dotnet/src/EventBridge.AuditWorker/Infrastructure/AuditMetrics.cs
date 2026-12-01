using Prometheus;

namespace EventBridge.AuditWorker.Infrastructure;

public static class AuditMetrics
{
    public static readonly Counter EventsProcessedTotal = Metrics.CreateCounter(
        "eventbridge_worker_events_processed_total",
        "Total number of events processed and persisted in audit database.");

    public static readonly Counter EventsDuplicatedTotal = Metrics.CreateCounter(
        "eventbridge_worker_events_duplicated_total",
        "Total number of duplicate events skipped via idempotency check.");

    public static readonly Counter EventsDlqTotal = Metrics.CreateCounter(
        "eventbridge_worker_events_dlq_total",
        "Total number of poison/failed events routed to the Dead Letter Queue.");

    public static readonly Histogram ProcessingDurationSeconds = Metrics.CreateHistogram(
        "eventbridge_worker_processing_duration_seconds",
        "Duration of event processing in seconds.");
}

using EventBridge.AuditWorker.Infrastructure;
using EventBridge.AuditWorker.Services;
using FluentAssertions;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Logging.Abstractions;
using Xunit;

namespace EventBridge.AuditWorker.Tests;

public sealed class OrderEventProcessorTests
{
    private static AuditDbContext CreateInMemoryDbContext()
    {
        var options = new DbContextOptionsBuilder<AuditDbContext>()
            .UseInMemoryDatabase(databaseName: Guid.NewGuid().ToString())
            .Options;
        return new AuditDbContext(options);
    }

    [Fact]
    public async Task ProcessAsync_ShouldPersistAuditRecord_WhenKotlinPayloadIsValid()
    {
        await using var db = CreateInMemoryDbContext();
        var processor = new OrderEventProcessor(db, NullLogger<OrderEventProcessor>.Instance);

        var eventId = Guid.NewGuid();
        var orderId = Guid.NewGuid();
        var jsonFromKotlin = $$"""
            {
              "eventId": "{{eventId}}",
              "schemaVersion": "1.0",
              "eventType": "order.created",
              "occurredAt": "2026-12-01T18:30:00Z",
              "orderId": "{{orderId}}",
              "customerId": "cust-dotnet-01",
              "amount": 499.95,
              "currency": "brl",
              "traceId": "trace-xyz-123"
            }
            """;

        var outcome = await processor.ProcessAsync(jsonFromKotlin);

        outcome.Should().Be(EventProcessingOutcome.Processed);
        var saved = await db.AuditRecords.SingleAsync();
        saved.EventId.Should().Be(eventId);
        saved.OrderId.Should().Be(orderId);
        saved.CustomerId.Should().Be("cust-dotnet-01");
        saved.Amount.Should().Be(499.95m);
        saved.Currency.Should().Be("BRL");
        saved.TraceId.Should().Be("trace-xyz-123");
    }

    [Fact]
    public async Task ProcessAsync_ShouldReturnDuplicateAndNotPersistTwice_WhenSameEventArrivesAgain()
    {
        await using var db = CreateInMemoryDbContext();
        var processor = new OrderEventProcessor(db, NullLogger<OrderEventProcessor>.Instance);

        var eventId = Guid.NewGuid();
        var orderId = Guid.NewGuid();
        var payload = $$"""
            {
              "eventId": "{{eventId}}",
              "schemaVersion": "1.0",
              "eventType": "order.created",
              "occurredAt": "2026-12-01T18:30:00Z",
              "orderId": "{{orderId}}",
              "customerId": "cust-dup",
              "amount": 120.00,
              "currency": "BRL",
              "traceId": "trace-dup"
            }
            """;

        var firstOutcome = await processor.ProcessAsync(payload);
        var secondOutcome = await processor.ProcessAsync(payload);

        firstOutcome.Should().Be(EventProcessingOutcome.Processed);
        secondOutcome.Should().Be(EventProcessingOutcome.Duplicate);
        (await db.AuditRecords.CountAsync()).Should().Be(1);
    }

    [Theory]
    [InlineData("{invalid-json")]
    [InlineData("""{"eventId":"00000000-0000-0000-0000-000000000000","orderId":"11111111-1111-1111-1111-111111111111","customerId":"c1","amount":10,"currency":"BRL"}""")]
    [InlineData("""{"eventId":"22222222-2222-2222-2222-222222222222","orderId":"11111111-1111-1111-1111-111111111111","customerId":"c1","amount":-5,"currency":"BRL"}""")]
    public async Task ProcessAsync_ShouldThrowInvalidEventContractException_WhenPayloadIsMalformedOrInvalid(string invalidPayload)
    {
        await using var db = CreateInMemoryDbContext();
        var processor = new OrderEventProcessor(db, NullLogger<OrderEventProcessor>.Instance);

        var act = async () => await processor.ProcessAsync(invalidPayload);

        await act.Should().ThrowAsync<InvalidEventContractException>();
    }

    [Fact]
    public async Task RecordDeadLetterAsync_ShouldPersistDeadLetterEntry()
    {
        await using var db = CreateInMemoryDbContext();
        var processor = new OrderEventProcessor(db, NullLogger<OrderEventProcessor>.Instance);

        await processor.RecordDeadLetterAsync("""{"broken":true}""", "Invalid contract", "trace-dlq-1");

        var dlq = await db.DeadLetterRecords.SingleAsync();
        dlq.ErrorReason.Should().Be("Invalid contract");
        dlq.TraceId.Should().Be("trace-dlq-1");
    }

    [Fact]
    public async Task ProcessAsync_ShouldPersistOrderCancelledAsDistinctAuditEvent()
    {
        await using var db = CreateInMemoryDbContext();
        var processor = new OrderEventProcessor(db, NullLogger<OrderEventProcessor>.Instance);

        var orderId = Guid.NewGuid();
        var createdJson = $$"""
            {
              "eventId": "{{Guid.NewGuid()}}",
              "schemaVersion": "1.0",
              "eventType": "order.created",
              "occurredAt": "2026-12-03T18:00:00Z",
              "orderId": "{{orderId}}",
              "customerId": "cust-cancel-01",
              "amount": 100.00,
              "currency": "BRL",
              "traceId": "trace-create-01"
            }
            """;

        var cancelledJson = $$"""
            {
              "eventId": "{{Guid.NewGuid()}}",
              "schemaVersion": "1.0",
              "eventType": "order.cancelled",
              "occurredAt": "2026-12-03T18:05:00Z",
              "orderId": "{{orderId}}",
              "customerId": "cust-cancel-01",
              "amount": 100.00,
              "currency": "BRL",
              "traceId": "cancel-{{orderId}}"
            }
            """;

        (await processor.ProcessAsync(createdJson)).Should().Be(EventProcessingOutcome.Processed);
        (await processor.ProcessAsync(cancelledJson)).Should().Be(EventProcessingOutcome.Processed);

        var records = await db.AuditRecords.OrderBy(x => x.OccurredAt).ToListAsync();
        records.Should().HaveCount(2);
        records[0].EventType.Should().Be("order.created");
        records[1].EventType.Should().Be("order.cancelled");
    }
}

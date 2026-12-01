using EventBridge.AuditWorker.Infrastructure;
using EventBridge.AuditWorker.Services;
using Microsoft.EntityFrameworkCore;
using Prometheus;
using Serilog;

var builder = WebApplication.CreateBuilder(args);

builder.Host.UseSerilog((context, services, configuration) => configuration
    .ReadFrom.Configuration(context.Configuration)
    .Enrich.FromLogContext()
    .WriteTo.Console());

builder.Services.Configure<RabbitMqOptions>(builder.Configuration.GetSection("RabbitMq"));
builder.Services.AddDbContext<AuditDbContext>(options =>
    options.UseNpgsql(builder.Configuration.GetConnectionString("AuditDb")));

builder.Services.AddScoped<IEventProcessor, OrderEventProcessor>();
builder.Services.AddHostedService<RabbitMqConsumerService>();

var app = builder.Build();

using (var scope = app.Services.CreateScope())
{
    var db = scope.ServiceProvider.GetRequiredService<AuditDbContext>();
    await db.Database.EnsureCreatedAsync();
}

app.MapGet("/health", () => Results.Ok(new { status = "UP", service = "audit-worker-dotnet" }));

app.MapGet("/api/v1/audits", async (AuditDbContext db, CancellationToken ct) =>
{
    var items = await db.AuditRecords
        .AsNoTracking()
        .OrderByDescending(x => x.ProcessedAt)
        .Take(50)
        .ToListAsync(ct);

    return Results.Ok(items);
});

app.MapGet("/api/v1/audits/dead-letters", async (AuditDbContext db, CancellationToken ct) =>
{
    var items = await db.DeadLetterRecords
        .AsNoTracking()
        .OrderByDescending(x => x.FailedAt)
        .Take(50)
        .ToListAsync(ct);

    return Results.Ok(items);
});

app.MapMetrics();

app.Run();

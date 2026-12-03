using System.Security.Cryptography;
using System.Text;
using EventBridge.AuditWorker.Infrastructure;
using EventBridge.AuditWorker.Services;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.EntityFrameworkCore;
using Microsoft.IdentityModel.Tokens;
using Prometheus;
using Serilog;

var builder = WebApplication.CreateBuilder(args);

builder.Host.UseSerilog((context, services, configuration) => configuration
    .ReadFrom.Configuration(context.Configuration)
    .Enrich.FromLogContext()
    .WriteTo.Console());

var jwtSecret = (builder.Configuration["Jwt:Secret"] ?? "EventBridgeLabDevSecretKeyChangeInProd32Chars!")
    .PadRight(32, '_');
var jwtIssuer = builder.Configuration["Jwt:Issuer"] ?? "eventbridge-lab";
var signingKey = new SymmetricSecurityKey(Encoding.UTF8.GetBytes(jwtSecret));

builder.Services.AddAuthentication(JwtBearerDefaults.AuthenticationScheme)
    .AddJwtBearer(options =>
    {
        options.MapInboundClaims = false;
        options.TokenValidationParameters = new TokenValidationParameters
        {
            ValidateIssuer = true,
            ValidIssuer = jwtIssuer,
            ValidateAudience = false,
            ValidateLifetime = true,
            ValidateIssuerSigningKey = true,
            IssuerSigningKey = signingKey,
            RoleClaimType = "roles",
            NameClaimType = "sub",
            ClockSkew = TimeSpan.FromSeconds(30)
        };
        options.Events = new JwtBearerEvents
        {
            OnMessageReceived = context =>
            {
                if (context.Request.Cookies.TryGetValue("eb_access_token", out var cookieToken) &&
                    !string.IsNullOrWhiteSpace(cookieToken))
                {
                    context.Token = cookieToken;
                }
                return Task.CompletedTask;
            }
        };
    });

builder.Services.AddAuthorization(options =>
{
    options.AddPolicy("AuditRead", policy => policy.RequireRole("ADMIN", "AUDITOR"));
    options.AddPolicy("AdminOnly", policy => policy.RequireRole("ADMIN"));
});

builder.Services.Configure<RabbitMqOptions>(builder.Configuration.GetSection("RabbitMq"));
builder.Services.AddDbContext<AuditDbContext>(options =>
    options.UseNpgsql(builder.Configuration.GetConnectionString("AuditDb")));

builder.Services.AddScoped<IEventProcessor, OrderEventProcessor>();
builder.Services.AddHostedService<RabbitMqConsumerService>();

var app = builder.Build();

for (var attempt = 1; attempt <= 5; attempt++)
{
    try
    {
        using var scope = app.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<AuditDbContext>();
        await db.Database.EnsureCreatedAsync();
        break;
    }
    catch when (attempt < 5)
    {
        await Task.Delay(TimeSpan.FromSeconds(2));
    }
}

app.Use(async (context, next) =>
{
    context.Response.Headers["X-Content-Type-Options"] = "nosniff";
    await next();
});

app.UseAuthentication();
app.UseAuthorization();

app.Use(async (context, next) =>
{
    var method = context.Request.Method;
    var isMutating = HttpMethods.IsPost(method) || HttpMethods.IsPut(method) ||
                     HttpMethods.IsPatch(method) || HttpMethods.IsDelete(method);

    if (isMutating &&
        context.Request.Cookies.ContainsKey("eb_access_token") &&
        string.IsNullOrWhiteSpace(context.Request.Headers.Authorization))
    {
        var csrfCookie = context.Request.Cookies["XSRF-TOKEN"];
        var csrfHeader = context.Request.Headers["X-XSRF-TOKEN"].ToString();
        var valid = !string.IsNullOrEmpty(csrfCookie) &&
                    !string.IsNullOrEmpty(csrfHeader) &&
                    csrfCookie.Length == csrfHeader.Length &&
                    CryptographicOperations.FixedTimeEquals(
                        Encoding.UTF8.GetBytes(csrfCookie),
                        Encoding.UTF8.GetBytes(csrfHeader));

        if (!valid)
        {
            context.Response.StatusCode = StatusCodes.Status403Forbidden;
            context.Response.ContentType = "application/problem+json";
            await context.Response.WriteAsync(
                """{"type":"https://eventbridge.local/errors/csrf","title":"Forbidden","status":403,"detail":"Invalid or missing X-XSRF-TOKEN"}""");
            return;
        }
    }

    await next();
});

app.MapGet("/health", () => Results.Ok(new { status = "UP", service = "audit-worker-dotnet" }));

app.MapGet("/api/v1/audits", async (
    AuditDbContext db,
    int page = 1,
    int pageSize = 20,
    string? eventType = null,
    string? search = null,
    CancellationToken ct = default) =>
{
    var safePage = Math.Max(1, page);
    var safeSize = Math.Clamp(pageSize, 1, 100);

    var query = db.AuditRecords.AsNoTracking().AsQueryable();

    if (!string.IsNullOrWhiteSpace(eventType))
    {
        var typeFilter = eventType.Trim();
        query = query.Where(x => x.EventType == typeFilter);
    }

    if (!string.IsNullOrWhiteSpace(search))
    {
        var term = search.Trim().ToLower();
        query = query.Where(x =>
            x.CustomerId.ToLower().Contains(term) ||
            x.TraceId.ToLower().Contains(term));
    }

    var totalCount = await query.CountAsync(ct);
    var items = await query
        .OrderByDescending(x => x.ProcessedAt)
        .Skip((safePage - 1) * safeSize)
        .Take(safeSize)
        .ToListAsync(ct);

    return Results.Ok(new
    {
        items,
        page = safePage,
        pageSize = safeSize,
        totalCount
    });
}).RequireAuthorization("AuditRead");

app.MapGet("/api/v1/audits/dead-letters", async (AuditDbContext db, CancellationToken ct) =>
{
    var items = await db.DeadLetterRecords
        .AsNoTracking()
        .OrderByDescending(x => x.FailedAt)
        .Take(50)
        .ToListAsync(ct);

    return Results.Ok(items);
}).RequireAuthorization("AuditRead");

app.MapPost("/api/v1/audits/dead-letters/{id:guid}/reprocess", async (
    Guid id,
    AuditDbContext db,
    IEventProcessor processor,
    CancellationToken ct) =>
{
    var record = await db.DeadLetterRecords.FirstOrDefaultAsync(x => x.Id == id, ct);
    if (record is null)
        return Results.NotFound(new { detail = "Dead letter record not found" });

    try
    {
        var outcome = await processor.ProcessAsync(record.RawPayload, ct);
        db.DeadLetterRecords.Remove(record);
        await db.SaveChangesAsync(ct);
        return Results.Ok(new { reprocessed = true, outcome = outcome.ToString() });
    }
    catch (InvalidEventContractException ex)
    {
        return Results.BadRequest(new { reprocessed = false, detail = ex.Message });
    }
}).RequireAuthorization("AdminOnly");

app.MapMetrics();

app.Run();

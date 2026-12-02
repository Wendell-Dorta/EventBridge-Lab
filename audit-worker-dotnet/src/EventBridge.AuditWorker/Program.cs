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
});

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

app.Use(async (context, next) =>
{
    context.Response.Headers["X-Content-Type-Options"] = "nosniff";
    await next();
});

app.UseAuthentication();
app.UseAuthorization();

app.MapGet("/health", () => Results.Ok(new { status = "UP", service = "audit-worker-dotnet" }));

app.MapGet("/api/v1/audits", async (AuditDbContext db, CancellationToken ct) =>
{
    var items = await db.AuditRecords
        .AsNoTracking()
        .OrderByDescending(x => x.ProcessedAt)
        .Take(50)
        .ToListAsync(ct);

    return Results.Ok(items);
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

app.MapMetrics();

app.Run();

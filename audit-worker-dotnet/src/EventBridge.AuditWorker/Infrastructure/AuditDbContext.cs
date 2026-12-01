using EventBridge.AuditWorker.Domain;
using Microsoft.EntityFrameworkCore;

namespace EventBridge.AuditWorker.Infrastructure;

public sealed class AuditDbContext(DbContextOptions<AuditDbContext> options) : DbContext(options)
{
    public DbSet<AuditRecord> AuditRecords => Set<AuditRecord>();
    public DbSet<DeadLetterRecord> DeadLetterRecords => Set<DeadLetterRecord>();

    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        modelBuilder.Entity<AuditRecord>(entity =>
        {
            entity.ToTable("audit_records");
            entity.HasKey(x => x.Id);
            entity.HasIndex(x => x.EventId).IsUnique();
            entity.Property(x => x.CustomerId).HasMaxLength(100).IsRequired();
            entity.Property(x => x.Amount).HasPrecision(15, 2);
            entity.Property(x => x.Currency).HasMaxLength(3).IsRequired();
            entity.Property(x => x.EventType).HasMaxLength(100).IsRequired();
            entity.Property(x => x.TraceId).HasMaxLength(120).IsRequired();
        });

        modelBuilder.Entity<DeadLetterRecord>(entity =>
        {
            entity.ToTable("dead_letter_records");
            entity.HasKey(x => x.Id);
            entity.Property(x => x.RawPayload).IsRequired();
            entity.Property(x => x.ErrorReason).HasMaxLength(1000).IsRequired();
            entity.Property(x => x.TraceId).HasMaxLength(120);
        });
    }
}

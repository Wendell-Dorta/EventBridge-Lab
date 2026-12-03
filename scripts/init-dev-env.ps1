$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root ".env"

if (Test-Path $envFile) {
  Write-Output ".env already exists at $envFile. Remove it first if you want to regenerate."
  exit 0
}

function New-RandomHex([int]$bytes) {
  $buf = New-Object byte[] $bytes
  $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
  $rng.GetBytes($buf)
  return ($buf | ForEach-Object { $_.ToString("x2") }) -join ""
}

$pgPass = New-RandomHex 16
$mqPass = New-RandomHex 16
$jwtSecret = New-RandomHex 32
$railsSecret = New-RandomHex 64
$adminPass = "Adm!" + (New-RandomHex 8) + "9A"
$grafanaPass = "Grf!" + (New-RandomHex 8) + "9A"

$content = @"
POSTGRES_USER=eventbridge
POSTGRES_PASSWORD=$pgPass
RABBITMQ_USER=eventbridge_mq
RABBITMQ_PASS=$mqPass
JWT_SECRET=$jwtSecret
RAILS_SECRET_KEY_BASE=$railsSecret
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_EMAIL=admin@eventbridge.local
BOOTSTRAP_ADMIN_PASSWORD=$adminPass
COOKIE_SECURE=true
CORS_ALLOWED_ORIGINS=https://localhost
SPRING_PROFILES_ACTIVE=prod
GRAFANA_USER=admin
GRAFANA_PASSWORD=$grafanaPass
"@

Set-Content -Path $envFile -Value $content -Encoding UTF8
Write-Output "Generated $envFile with cryptographic random secrets."
Write-Output "Bootstrap admin user: admin | Password: $adminPass"

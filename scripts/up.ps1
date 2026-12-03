param(
  [switch]$ResetVolumes
)

$ErrorActionPreference = 'Stop'
if (Get-Variable -Name PSNativeCommandUseErrorActionPreference -ErrorAction SilentlyContinue) {
  $PSNativeCommandUseErrorActionPreference = $false
}

$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root ".env"
$generatedEnv = $false

if (-not (Test-Path $envFile)) {
  & (Join-Path $PSScriptRoot "init-dev-env.ps1")
  $generatedEnv = $true
}

Push-Location $root
try {
  $prevErrAction = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'

  if ($ResetVolumes -or $generatedEnv) {
    Write-Output "Ensuring clean PostgreSQL volume for fresh schema & credentials..."
    cmd /c "docker compose down -v >nul 2>&1"
    cmd /c "docker volume rm -f eventbridge-lab_postgres_data >nul 2>&1"
  }

  Write-Output "Building and starting EventBridge Lab stack..."
  docker compose up --build -d
  $upExit = $LASTEXITCODE
  $ErrorActionPreference = $prevErrAction
  if ($upExit -ne 0) {
    exit $upExit
  }

  Write-Output "Waiting for HTTPS gateway readiness at https://localhost..."
  for ($i = 1; $i -le 45; $i++) {
    try {
      $code = & curl.exe -k -s -o NUL -w "%{http_code}" https://localhost/api/v1/auth/csrf
      if ($code -eq "200") {
        Write-Output "Gateway ready (HTTP $code). Open https://localhost"
        exit 0
      }
    } catch { }
    Start-Sleep -Seconds 2
  }

  Write-Warning "Gateway did not return 200 within 90s; check 'docker compose ps' and 'docker compose logs'."
} finally {
  Pop-Location
}

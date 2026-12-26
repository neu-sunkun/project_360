$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$originalLocation = Get-Location
$failed = @()
function Invoke-Check([string]$name, [string]$directory, [string]$program, [string[]]$arguments) {
  Write-Host "`n=== $name ===" -ForegroundColor Cyan
  Push-Location (Join-Path $root $directory)
  try {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) {
      $script:failed += $name
      Write-Host "FAIL $name (exit $LASTEXITCODE)" -ForegroundColor Red
    } else {
      Write-Host "PASS $name" -ForegroundColor Green
    }
  } catch {
    $script:failed += $name
    Write-Host "FAIL $name : $_" -ForegroundColor Red
  } finally {
    Pop-Location
  }
}

try {
  Invoke-Check 'Frontend host and Flowable tests' 'frontend' 'npm' @('test')
  $remotes = @('mfe-client360', 'mfe-inhousesystems', 'mfe-cdb', 'mfe-mastersearch', 'mfe-reporting', 'mfe-admin')
  foreach ($package in $remotes) {
    Invoke-Check "$package contract/unit tests" $package 'npm' @('test')
  }
  foreach ($package in (@('frontend') + $remotes)) {
    Invoke-Check "$package build" $package 'npm' @('run', 'build')
  }
  Invoke-Check 'Cases build' 'frontend' 'npm' @('run', 'build:cases')
  Invoke-Check 'Remote manifest contracts' '.' 'node' @('scripts/verify-remotes.mjs')
} finally {
  Set-Location $originalLocation
}

if ($failed.Count) {
  Write-Host "`nFailed checks: $($failed -join ', ')" -ForegroundColor Red
  exit 1
}
Write-Host "`nAll selected checks passed." -ForegroundColor Green

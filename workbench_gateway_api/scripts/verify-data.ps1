param([string]$ComposeProject = 'workbench_gateway_api')
$ErrorActionPreference = 'Stop'
# Uses the running API container's real environment and restricted database roles.
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
  docker compose -p $ComposeProject exec -T api java '-Dloader.main=com.workbench.tools.VerifyData' -cp /app/backend.jar org.springframework.boot.loader.launch.PropertiesLauncher
  if ($LASTEXITCODE -ne 0) { throw 'Read-only database verification failed.' }
} finally { Pop-Location }

[CmdletBinding()]
param([string[]]$Services)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$targets = [ordered]@{
    'api'                  = 'workbench_gateway_api'
    'client360-service'    = 'services/client360_service'
    'mastersearch-service' = 'services/mastersearch_service'
    'inhousesystems-service' = 'services/inhousesystems_service'
    'cdb-service'          = 'services/cdb_service'
    'export'               = 'services/export_service'
    'mailbox-intake'       = 'services/mailbox_intake_service'
    'inbox'                = 'services/notification_inbox_service'
    'entra-service'        = 'services/entra_service'
    'frontend'             = 'workbench_appshell/frontend'
    'mfe-client360'        = 'workbench_appshell/mfe-client360'
    'mfe-inhousesystems'   = 'workbench_appshell/mfe-inhousesystems'
    'mfe-mastersearch'     = 'workbench_appshell/mfe-mastersearch'
    'mfe-cdb'              = 'workbench_appshell/mfe-cdb'
    'mfe-admin'            = 'workbench_appshell/mfe-admin'
    'mfe-reporting'        = 'workbench_appshell/mfe-reporting'
    'mfe-cases'            = 'workbench_appshell'
    'mfe-delegation'       = 'workbench_appshell'
    'mfe-pif'              = 'workbench_appshell/mfe-pif'
    'mfe-uam'              = 'workbench_appshell/mfe-uam'
}
if (!$Services) { $Services = @($targets.Keys) }
foreach ($name in $Services) {
    if (!$targets.Contains($name)) { throw "Unknown local build service: $name" }
    $context = Join-Path $root $targets[$name]
    $options = switch ($name) {
        'mfe-cases'      { @('-f', (Join-Path $context 'mfe-cases/Dockerfile')) }
        'mfe-delegation' { @('-f', (Join-Path $context 'mfe-delegation/Dockerfile')) }
        'frontend'       { @('--target', 'local') }
        'inbox'         { @('-f', (Join-Path $PSScriptRoot 'shared-java.Dockerfile'), '--target', 'inbox') }
        'entra-service' { @('-f', (Join-Path $PSScriptRoot 'shared-java.Dockerfile'), '--target', 'entra') }
    }
    $dockerArgs = @('build', '--progress', 'plain', '-t', "project360-local/${name}:cutover") +
        @($options | Where-Object { $_ }) + @($context)
    & docker @dockerArgs
    if ($LASTEXITCODE -ne 0) { throw "Docker build failed for $name" }
}

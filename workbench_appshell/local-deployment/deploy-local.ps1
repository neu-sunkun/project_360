[CmdletBinding()]
param(
    [string[]]$Services = @('frontend','mfe-client360','mfe-inhousesystems','mfe-cdb','mfe-mastersearch','mfe-reporting','mfe-cases','mfe-admin','mfe-delegation'),
    [switch]$SkipBuild,
    [switch]$RemoveObsoleteContainers,
    [switch]$AllowExistingDegradedUpstreams
)
$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$allowed = @('frontend','mfe-client360','mfe-inhousesystems','mfe-cdb','mfe-mastersearch','mfe-reporting','mfe-cases','mfe-admin','mfe-delegation')
$obsolete = @('pif-ui','client-360-ui','inhouse-systems-ui','master-search-ui','cases-ui','executions-ui','workflows-ui','decisions-ui','email-template-editor','case-configuration-ui','business-calendars-ui','dead-letters-ui')
$requiredInfra = @('postgres','search-db','redis','keycloak')
$project = 'workbench_appshell'
$deploymentRevision = $null
$localEnv = Join-Path $repoRoot 'deployment/local.env'
if (!$Services.Count -or @($Services | Where-Object { $_ -notin $allowed }).Count) {
    throw "Only application services may be replaced: $($allowed -join ', ')"
}

function Invoke-Docker([string[]]$DockerArgs) {
    & docker @DockerArgs
    if ($LASTEXITCODE -ne 0) { throw "Docker command failed: $($DockerArgs[0..([Math]::Min(2,$DockerArgs.Count-1))] -join ' ')" }
}
function Assert-HttpReady([string]$Url, [string]$Stage, [string]$Hint = '') {
    $failure = 'No response'
    for ($attempt = 1; $attempt -le 3; $attempt++) {
        try {
            $probe = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 15
            if ($probe.StatusCode -eq 200) { return }
            $failure = "HTTP $([int]$probe.StatusCode)"
        } catch {
            # Report the destination/status, not a response body that could contain data.
            $status = $_.Exception.Response.StatusCode
            $failure = if ($null -ne $status) { "HTTP $([int]$status)" } else { 'Connection or request failed' }
        }
        if ($attempt -lt 3) { Start-Sleep -Seconds 2 }
    }
    throw "$Stage probe failed: $Url ($failure after 3 attempts). $Hint"
}
function Assert-Revision {
    $revision = ([string](& git -C $repoRoot rev-parse --verify HEAD)).Trim()
    if ($LASTEXITCODE -ne 0 -or $revision -notmatch '^[a-fA-F0-9]{40,64}$') { throw 'Cannot identify the local checkout revision. No containers changed.' }
    if ($script:deploymentRevision -and $revision -ne $script:deploymentRevision) { throw 'Checkout revision changed during deployment. No containers changed.' }
    $script:deploymentRevision = $revision
}
function Read-UpstreamBaseline {
    $result = Invoke-WebRequest -UseBasicParsing -SkipHttpErrorCheck -Uri 'http://localhost:4000/ready' -TimeoutSec 15
    if ($result.StatusCode -notin @(200,503)) { throw 'Cannot establish gateway readiness baseline. No UI containers changed.' }
    $body = $result.Content | ConvertFrom-Json -AsHashtable
    if ($body.upstreams -isnot [System.Collections.IDictionary]) { throw 'Invalid gateway readiness baseline. No UI containers changed.' }
    return $body.upstreams
}
function Get-WorkbenchContainers {
    $ids = @(& docker ps -a --filter "label=com.docker.compose.project=$project" --format '{{.ID}}')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inventory Docker containers.' }
    if (!$ids.Count) { return @() }
    $raw = & docker inspect @ids
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect Workbench containers.' }
    return @($raw | ConvertFrom-Json)
}
$compose = @('compose','-p',$project,'--project-directory',$repoRoot)
if (Test-Path -LiteralPath $localEnv) { $compose += @('--env-file',$localEnv) }
Assert-Revision
$lanEnv = Join-Path $repoRoot 'deployment/lan.env'
$lanEnabled = Test-Path -LiteralPath $lanEnv -PathType Leaf
if ($lanEnabled) {
    if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'LAN deployment requires PowerShell 7: run pwsh -File local-deployment/deploy-local.ps1.' }
    # UI maintenance reuses the existing registry and TLS. Registry refresh is
    # an explicit setup/API operation, never a side effect of replacing a UI.
    # Older lan.env files need no LAN_MODULES_SOURCE for ordinary deployment.
    $lanSettings = @{}
    foreach ($line in Get-Content -LiteralPath $lanEnv) {
        if ($line -match '^([^#=]+)=(.*)$') { $lanSettings[$matches[1].Trim()] = $matches[2].Trim() }
    }
    foreach ($name in @('LAN_IP','LAN_PUBLIC_ORIGIN','LAN_CERT_DIRECTORY','LAN_MODULES_FILE')) {
        if (!$lanSettings[$name]) { throw "Missing $name in deployment/lan.env. No containers changed." }
    }
    if (!(Test-Path -LiteralPath $lanSettings['LAN_CERT_DIRECTORY'] -PathType Container) -or
        !(Test-Path -LiteralPath $lanSettings['LAN_MODULES_FILE'] -PathType Leaf)) {
        throw 'Existing LAN TLS/registry paths must be available. No containers changed.'
    }
    $compose += @('--env-file',$lanEnv)
}
$compose += @('-f',(Join-Path $repoRoot 'docker-compose.yml'),'-f',(Join-Path $PSScriptRoot 'compose.local.yml'))
if ($lanEnabled) { $compose += @('-f',(Join-Path $PSScriptRoot 'compose.lan.yml')) }

Push-Location $repoRoot
try {
    Assert-Revision
    Invoke-Docker ($compose + @('config','--quiet'))
    $containers = Get-WorkbenchContainers
    foreach ($name in $requiredInfra) {
        $container = @($containers | Where-Object { $_.Config.Labels.'com.docker.compose.service' -eq $name })
        if (!$container.Count -or @($container | Where-Object { !$_.State.Running }).Count) { throw "Existing Workbench $name must be running. This script never recreates infrastructure or deletes volumes." }
    }
    # Check all upstreams from the host without changing their owned stacks.
    $upstreamBaseline = if ($AllowExistingDegradedUpstreams) { Read-UpstreamBaseline } else { $null }
    foreach ($url in $(if ($AllowExistingDegradedUpstreams) { @() } else { @('http://localhost:8080/actuator/health','http://localhost:8081/actuator/health','http://localhost:8082/actuator/health') })) {
        Assert-HttpReady $url 'Preflight' 'Restore the owning upstream service. No UI containers changed.'
    }
    foreach ($url in $(if ($AllowExistingDegradedUpstreams) { @('http://localhost:4000/health') } else { @('http://localhost:4000/health','http://localhost:4000/ready') })) {
        Assert-HttpReady $url 'Preflight' 'Restore the independently deployed Workbench API. No UI containers changed.'
    }
    if ('mfe-cases' -notin $Services) {
        # Readiness does not cover the separately hosted Cases static assets.
        # Probe through the API so this also works when frontend is stopped.
        Assert-HttpReady 'http://localhost:4000/ui/cases/manifest.json' 'Preflight' 'Ensure the existing mfe-cases container is running, or include mfe-cases in -Services. No UI containers changed.'
    }
    if (!$SkipBuild) { Invoke-Docker ($compose + @('build') + $Services) }
    Assert-Revision
    $containers = Get-WorkbenchContainers
    $old = @($containers | Where-Object { $_.Config.Labels.'com.docker.compose.service' -in $obsolete })
    # Only old remotes holding the selected new remote ports must stop before cutover.
    $ports = @{ 'mfe-client360'=5175; 'mfe-inhousesystems'=5176; 'mfe-cdb'=5183; 'mfe-mastersearch'=5177; 'mfe-reporting'=5178; 'mfe-cases'=5189; 'mfe-admin'=5180 }
    $selectedPorts = @($Services | Where-Object { $ports.ContainsKey($_) } | ForEach-Object { [string]$ports[$_] })
    $conflicts = @($old | Where-Object { $_.State.Running -and @($_.NetworkSettings.Ports.PSObject.Properties | ForEach-Object { $_.Value } | Where-Object { $_.HostPort -in $selectedPorts }).Count })
    if ($conflicts.Count -and !$RemoveObsoleteContainers) { throw 'Obsolete UI containers hold the new remote ports. Rerun with -RemoveObsoleteContainers after reviewing docs/deployment.md.' }
    $cutoverStops = @($conflicts)
    $stopped = @()
    try {
        foreach ($container in $cutoverStops) {
            Invoke-Docker @('stop',$container.Id)
            $stopped += $container.Id
        }
        Invoke-Docker ($compose + @('up','-d','--no-deps','--no-build','--force-recreate','--wait','--wait-timeout','120') + $Services)
        foreach ($url in @('http://localhost:4000/health','http://localhost:4000/ready','http://localhost:5173/health','http://localhost:5173/workflow/workflows','http://localhost:5173/workflow/email-templates','http://localhost:5173/workflow/cases','http://localhost:5173/ui/cases/manifest.json')) {
            if ($AllowExistingDegradedUpstreams -and $url -eq 'http://localhost:4000/ready') { continue }
            Assert-HttpReady $url 'Deployment' 'Selected UI containers may already be updated; check this endpoint before retrying.'
        }
        if ('mfe-cdb' -in $Services) {
            Assert-HttpReady 'http://localhost:4000/ui/cdb/manifest.json' 'Deployment' 'Check the CDB asset gateway.'
            Assert-HttpReady 'http://localhost:5173/ui/cdb/manifest.json' 'Deployment' 'Check the shell CDB asset route.'
            Assert-HttpReady 'http://localhost:4014/ready' 'Deployment' 'Check the independently owned CDB service.'
        }
        if ($AllowExistingDegradedUpstreams) {
            $afterUpstreams = Read-UpstreamBaseline
            foreach ($name in $upstreamBaseline.Keys) {
                if ($upstreamBaseline[$name] -eq 'up' -and $afterUpstreams[$name] -ne 'up') { throw "Upstream $name regressed during UI deployment." }
            }
            Write-Output 'Gateway upstream baseline preserved; existing unrelated degradation was not bypassed or repaired.'
        }
        if ('mfe-delegation' -in $Services) {
            Assert-HttpReady 'http://localhost:4000/ui/delegation/manifest.json' 'Deployment' 'Check the selected mfe-delegation service and initial Java API integration.'
        }
        if ('mfe-admin' -in $Services) {
            Assert-HttpReady 'http://localhost:4000/ui/admin/manifest.json' 'Deployment' 'Check the selected mfe-admin service and Java API asset integration.'
            Assert-HttpReady 'http://localhost:5173/ui/admin/manifest.json' 'Deployment' 'Check the shell Access Rights asset proxy.'
        }
    } catch {
        # Keep obsolete containers for diagnosis/rollback; do not delete them after a failed probe.
        if ($stopped.Count) {
            Write-Warning "Deployment failed. Obsolete containers were retained; stopped IDs: $($stopped -join ', '). Restore prior application images before restarting containers that share ports."
        } else {
            Write-Warning 'Deployment did not pass verification. Selected UI containers may already be updated. No obsolete containers were stopped or removed.'
        }
        throw
    }
    if ($RemoveObsoleteContainers) {
        $currentServices = @((Get-WorkbenchContainers | Where-Object { $_.State.Running }).Config.Labels | ForEach-Object { $_.'com.docker.compose.service' })
        $requiredReplacements = @('frontend','mfe-cases','mfe-client360','mfe-inhousesystems','mfe-mastersearch','mfe-reporting')
        if (@($requiredReplacements | Where-Object { $_ -notin $currentServices }).Count) { throw 'Cleanup requires all replacement application containers to be running.' }
        foreach ($container in $old) {
            # Explicit service allowlist + verified Compose project; no global prune or volume deletion.
            Invoke-Docker @('rm','-f',$container.Id)
        }
        Write-Output "Removed $($old.Count) obsolete Workbench UI containers. All data volumes and required infrastructure were retained."
    }
    Invoke-Docker ($compose + @('ps'))
    Write-Output 'Workbench is available at http://localhost:5173. Its configured Entra sign-in remains enabled.'
    if ($lanEnabled) {
        $lanOrigin = (Get-Content -LiteralPath $lanEnv | Where-Object { $_ -like 'LAN_PUBLIC_ORIGIN=*' }) -replace '^LAN_PUBLIC_ORIGIN=', ''
        Write-Output "LAN HTTPS listener: $lanOrigin. Entra redirect registration and client certificate trust are required."
    }
} finally { Pop-Location }

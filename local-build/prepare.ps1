[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$oldRoot = Split-Path -Parent (Split-Path -Parent $root)
$private = Join-Path $root '.local/project360'
$gateway = Join-Path $root 'workbench_gateway_api'
$oldGateway = Join-Path $oldRoot 'workbench_backend'
$network = 'workbench_appshell_default'
$services = @(
    'api', 'client360-service', 'mastersearch-service', 'inhousesystems-service',
    'cdb-service', 'export', 'inbox', 'entra-service', 'mailbox-intake', 'frontend',
    'mfe-client360', 'mfe-inhousesystems', 'mfe-mastersearch', 'mfe-cdb', 'mfe-reporting',
    'mfe-cases', 'mfe-admin', 'mfe-delegation', 'mfe-pif', 'mfe-uam'
)
$taskNames = @('Workbench Gold Refresh (Local)', 'Workbench Daily Processing Monitor (Local)')

function WindowsPath([string]$Source) {
    if ($Source -match '^/run/desktop/mnt/host/([a-z])/(.+)$') {
        return "$($Matches[1]):/$($Matches[2])"
    }
    return $Source
}

New-Item -ItemType Directory -Path $private -Force | Out-Null
if (Test-Path -LiteralPath (Join-Path $private 'cutover-completed')) {
    throw 'The cutover already ran. Preserve its rollback metadata.'
}
$active = @(& docker ps -q)
if ($LASTEXITCODE -ne 0 -or !$active.Count) { throw 'Cannot inspect active Docker containers.' }
$containers = & docker inspect $active | ConvertFrom-Json -AsHashtable
if ($LASTEXITCODE -ne 0) { throw 'Docker inspection failed.' }
$compose = @{
    name = 'project360-local'
    services = [ordered]@{}
    networks = @{ workbench = @{ external = $true; name = $network } }
    volumes = @{}
}
$baseline = [ordered]@{}
foreach ($name in $services) {
    $matchesForService = @($containers | Where-Object {
        $_.Config.Labels -and $_.Config.Labels['com.docker.compose.service'] -eq $name -and
            $_.Config.Labels['com.docker.compose.oneoff'] -ne 'True'
    })
    if ($matchesForService.Count -ne 1) { throw "Expected one running container for $name." }
    $current = $matchesForService[0]
    $endpoint = $current.NetworkSettings.Networks[$network]
    if (!$endpoint) { throw "$name is missing from the Workbench network." }
    $defaults = & docker image inspect $current.Image | ConvertFrom-Json -AsHashtable
    if ($LASTEXITCODE -ne 0) { throw "Could not inspect the rollback image for $name." }
    $environment = [ordered]@{}
    foreach ($setting in $current.Config.Env) {
        if ($setting -notin $defaults[0].Config.Env) {
            $equals = $setting.IndexOf('=')
            $environment[$setting.Substring(0, $equals)] = $setting.Substring($equals + 1)
        }
    }
    $mounts = foreach ($mount in $current.Mounts) {
        if ($mount.Type -eq 'volume') {
            $compose.volumes[$mount.Name] = @{ external = $true }
            @{ type = 'volume'; source = $mount.Name; target = $mount.Destination; read_only = !$mount.RW }
        } elseif ($mount.Type -eq 'bind') {
            $source = WindowsPath $mount.Source
            if ($name -eq 'api' -and $mount.Destination -match '^/run/workbench-daily/(requests|status)$') {
                $source = Join-Path $gateway ".local/daily-processing/$($Matches[1])"
                New-Item -ItemType Directory -Path $source -Force | Out-Null
            } else {
                if (!(Test-Path -LiteralPath $source -PathType Leaf)) {
                    throw "Unexpected local mount for $name at $($mount.Destination)."
                }
                $destination = Join-Path $private "runtime/$name$($mount.Destination)"
                New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
                Copy-Item -LiteralPath $source -Destination $destination
                $source = $destination
            }
            @{ type = 'bind'; source = $source; target = $mount.Destination; read_only = !$mount.RW;
               bind = @{ create_host_path = $false } }
        } else { throw "Unhandled mount type for $name." }
    }
    if ($name -eq 'api') {
        $registry = Join-Path $private 'modules.json'
        $activeRegistry = if ($environment['MODULES_CONFIG_PATH']) {
            $configuredPath = $environment['MODULES_CONFIG_PATH']
            $mount = $current.Mounts | Where-Object Destination -eq $configuredPath | Select-Object -First 1
            if (!$mount) { throw 'Cannot locate the live gateway module registry mount.' }
            WindowsPath $mount.Source
        } else { Join-Path $oldGateway 'src/main/resources/config/modules.json' }
        Copy-Item -LiteralPath $activeRegistry -Destination $registry
        $target = '/run/workbench-local/modules.json'
        $mounts = @($mounts) + @(@{ type = 'bind'; source = $registry; target = $target; read_only = $true;
                                    bind = @{ create_host_path = $false } })
        $environment['MODULES_CONFIG_PATH'] = $target
        $environment['INHOUSESYSTEMS_SERVICE_URL'] = 'http://inhousesystems-service:8080'
    }
    if ($name -eq 'client360-service') {
        foreach ($key in @('GOLD_DATABASE_URL','CENTRALISED_ADDRESS_DATABASE_URL')) {
            if (!$environment[$key]) { throw "The existing Client 360 container has no $key." }
        }
        $environment['SERVICE_DATABASES'] = 'gold,centralised_address'
    }
    if ($name -eq 'cdb-service') {
        # The local logins still use the group roles activated by the old service.
        $environment['CDB_USE_LOCAL_GROUP_ROLES'] = 'true'
    }
    if ($name -eq 'export') {
        # The original export image used five peers. Reuse the gateway's current
        # six-peer public registry only after verifying the five existing pins.
        $exportTrust = Join-Path $private 'runtime/export/etc/workbench/feature-trust.json'
        $gatewayTrust = Join-Path $private 'runtime/api/etc/workbench/feature-trust.json'
        $existingTrust = Get-Content -LiteralPath $exportTrust -Raw | ConvertFrom-Json -AsHashtable
        $canonicalTrust = Get-Content -LiteralPath $gatewayTrust -Raw | ConvertFrom-Json -AsHashtable
        if ($canonicalTrust.Count -ne 6 -or !$canonicalTrust['pif-service']) {
            throw 'The active gateway has no compatible six-peer public registry.'
        }
        foreach ($entry in $existingTrust.GetEnumerator()) {
            $currentKey = $canonicalTrust[$entry.Key]
            if (!$currentKey -or $entry.Value.x -ne $currentKey.x -or $entry.Value.y -ne $currentKey.y) {
                throw 'The gateway and export service have different local feature keys.'
            }
        }
        Copy-Item -LiteralPath $gatewayTrust -Destination $exportTrust
    }
    $ports = foreach ($port in $current.HostConfig.PortBindings.GetEnumerator()) {
        $number, $protocol = $port.Key.Split('/')
        foreach ($binding in $port.Value) {
            $published = @{ target = [int]$number; published = [string]$binding.HostPort; protocol = $protocol }
            if ($binding.HostIp) { $published['host_ip'] = $binding.HostIp }
            $published
        }
    }
    $escapedEnvironment = [ordered]@{}
    foreach ($key in $environment.Keys) { $escapedEnvironment[$key] = $environment[$key].Replace('$', '$$') }
    $server = @{
        image = "project360-local/${name}:cutover"
        restart = $current.HostConfig.RestartPolicy.Name
        environment = $escapedEnvironment
        networks = @{ workbench = @{ aliases = @($endpoint.Aliases | Where-Object { $_ -ne $current.Name.TrimStart('/') }) } }
    }
    if (@($mounts).Count -gt 0 -and $mounts) { $server['volumes'] = @($mounts) }
    if (@($ports).Count -gt 0 -and $ports) { $server['ports'] = @($ports) }
    if ($current.HostConfig.ReadonlyRootfs) { $server['read_only'] = $true }
    if ($current.HostConfig.Tmpfs) { $server['tmpfs'] = @($current.HostConfig.Tmpfs.GetEnumerator() | ForEach-Object { "$($_.Key):$($_.Value)" }) }
    if ($current.HostConfig.CapDrop) { $server['cap_drop'] = $current.HostConfig.CapDrop }
    if ($current.HostConfig.SecurityOpt) { $server['security_opt'] = $current.HostConfig.SecurityOpt }
    if ($current.HostConfig.Memory) { $server['mem_limit'] = $current.HostConfig.Memory }
    if ($current.HostConfig.NanoCpus) { $server['cpus'] = $current.HostConfig.NanoCpus / 1e9 }
    if ($current.HostConfig.ExtraHosts) { $server['extra_hosts'] = $current.HostConfig.ExtraHosts }
    if ($current.Config.Healthcheck.Test) {
        $probe = @{ test = $current.Config.Healthcheck.Test; retries = $current.Config.Healthcheck.Retries }
        foreach ($pair in @(@('Interval','interval'),@('Timeout','timeout'),@('StartPeriod','start_period'))) {
            if ($current.Config.Healthcheck[$pair[0]]) {
                $probe[$pair[1]] = [string]($current.Config.Healthcheck[$pair[0]] / 1e6) + 'ms'
            }
        }
        $server['healthcheck'] = $probe
    }
    if ($name -eq 'export') {
        $server['healthcheck']['test'] = @('CMD','wget','--spider','-q','http://127.0.0.1:8080/ready')
    }
    $compose.services[$name] = $server
    $baseline[$name] = @{ name = $current.Name.TrimStart('/'); id = $current.Id; image = $current.Image }
}

# Master Search loads its account-scope rule from Client 360 during startup.
$compose.services['mastersearch-service']['depends_on'] = @{
    'client360-service' = @{ condition = 'service_healthy' }
}

# Store only private runtime configuration and immutable references; the original
# containers, image tags, PostgreSQL volumes and tasks remain in place.
$compose | ConvertTo-Json -Depth 30 | Set-Content -LiteralPath (Join-Path $private 'compose.json') -Encoding utf8
$baseline | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $private 'original-containers.json') -Encoding utf8

foreach ($file in @('.env.gold-refresh.local', '.env.rws.local')) {
    Copy-Item -LiteralPath (Join-Path $oldGateway $file) -Destination (Join-Path $gateway $file)
}
foreach ($file in @('cdb-daily.env', 'pdpa-daily.env')) {
    Copy-Item -LiteralPath (Join-Path $oldRoot ".local/$file") -Destination (Join-Path $root ".local/$file")
}
$rwsPath = '.local/rws-processing-20261104/runtime'
$rwsConfig = Join-Path $root $rwsPath
New-Item -ItemType Directory -Path $rwsConfig -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $oldRoot "$rwsPath/pgpass") -Destination (Join-Path $rwsConfig 'pgpass')
$rwsSettings = Get-Content -LiteralPath (Join-Path $oldRoot "$rwsPath/scheduler.env") -Raw
if ($rwsSettings -notmatch '(?m)^RWS_SCHEDULER_PGPASS=') { throw 'Missing RWS password file setting.' }
$localPgpass = (Join-Path $rwsConfig 'pgpass').Replace('\', '/')
$rwsSettings -replace '(?m)^RWS_SCHEDULER_PGPASS=.*$', "RWS_SCHEDULER_PGPASS=$localPgpass" |
    Set-Content -LiteralPath (Join-Path $rwsConfig 'scheduler.env') -Encoding utf8
foreach ($statePath in @('Dropbox', '.local/cdb-outbound', '.local/rws-outbound')) {
    $link = Join-Path $root $statePath
    $state = Join-Path $oldRoot $statePath
    if (!(Test-Path -LiteralPath $state -PathType Container)) { throw "Missing shared local data: $statePath" }
    if (!(Test-Path -LiteralPath $link)) {
        New-Item -ItemType Junction -Path $link -Target $state | Out-Null
    }
}
foreach ($task in $taskNames) {
    $slug = if ($task -like '*Gold*') { 'gold' } else { 'monitor' }
    Export-ScheduledTask -TaskName $task -ErrorAction Stop |
        Set-Content -LiteralPath (Join-Path $private "$slug-task.xml") -Encoding Unicode
}
& docker compose -f (Join-Path $private 'compose.json') config --quiet
if ($LASTEXITCODE -ne 0) { throw 'The private Compose configuration did not validate.' }
& docker compose --env-file (Join-Path $rwsConfig 'scheduler.env') -f (Join-Path $root 'database/rws/daily-processing/server/docker-compose.yml') config --quiet
if ($LASTEXITCODE -ne 0) { throw 'The RWS local job configuration did not validate.' }
Write-Output "Prepared $($services.Count) application services and backed up both original task definitions."

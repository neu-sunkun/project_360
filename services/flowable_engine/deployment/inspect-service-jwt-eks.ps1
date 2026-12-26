#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string]$Context,
    [ValidatePattern('^[a-z0-9][a-z0-9-]*$')][string]$Namespace = 'dev',
    [string]$Kubeconfig
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$base = @('--context', $Context, '--request-timeout=15s')
if ($Kubeconfig) { $base = @('--kubeconfig', (Resolve-Path -LiteralPath $Kubeconfig).Path) + $base }
$unavailable = [System.Collections.Generic.List[string]]::new()
function Read-Resource([string[]]$ResourceArgs, [switch]$Optional) {
    $raw = @(& kubectl @base @ResourceArgs 2>&1)
    if ($LASTEXITCODE -ne 0) {
        $description = $ResourceArgs -join ' '
        if (!$Optional) { throw "Cannot inspect $description. Check the explicit context, connectivity and read permissions. No resources changed." }
        $unavailable.Add($description)
        return $null
    }
    return (($raw -join "`n") | ConvertFrom-Json -AsHashtable)
}
$namespaceObject = Read-Resource -ResourceArgs @('get', 'namespace', $Namespace, '-o', 'json')
$pods = Read-Resource -ResourceArgs @('-n', $Namespace, 'get', 'pods', '-o', 'json')
$workloads = foreach ($name in @('workbench-api', 'workflow-service', 'case-api')) {
    $deployment = Read-Resource -ResourceArgs @('-n', $Namespace, 'get', 'deployment', $name, '-o', 'json') -Optional
    $service = Read-Resource -ResourceArgs @('-n', $Namespace, 'get', 'service', $name, '-o', 'json') -Optional
    $podSpec = if ($deployment) { $deployment.spec.template.spec } else { @{} }
    $transportSettings = foreach ($container in $podSpec.containers) {
        foreach ($setting in $container.env) {
            if ($setting.name -in @('SERVICE_AUTH_MODE', 'SERVICE_JWT_TRANSPORT', 'SERVICE_AUTH_TRANSPORT', 'SERVER_SSL_ENABLED')) {
                @{ container = $container.name; name = $setting.name; value = $setting.value }
            }
        }
    }
    $selectedPods = foreach ($pod in $pods.items) {
        $matches = $deployment -and $deployment.spec.selector.matchLabels.Count -gt 0
        if ($matches) {
            foreach ($label in $deployment.spec.selector.matchLabels.Keys) {
                if (($pod.metadata.labels ?? @{})[$label] -ne $deployment.spec.selector.matchLabels[$label]) { $matches = $false }
            }
        }
        if ($matches) {
            @{
                name = $pod.metadata.name
                containers = @($pod.spec.containers | ForEach-Object { $_.name })
                initContainers = @($pod.spec.initContainers | ForEach-Object { $_.name })
                meshCandidates = @($pod.spec.containers | Where-Object { $_.name -match 'istio-proxy|linkerd-proxy|envoy|ztunnel' } | ForEach-Object { $_.name })
            }
        }
    }
    @{
        deployment = $name
        found = [bool]$deployment
        serviceAccount = $podSpec.serviceAccountName
        servicePorts = @($service.spec.ports | ForEach-Object { @{ name = $_.name; port = $_.port; targetPort = $_.targetPort; appProtocol = $_.appProtocol } })
        transportSettings = @($transportSettings)
        pods = @($selectedPods)
    }
}
$crds = Read-Resource -ResourceArgs @('get', 'customresourcedefinitions', '-o', 'json') -Optional
$policies = foreach ($type in @('peerauthentications.security.istio.io', 'destinationrules.networking.istio.io', 'authorizationpolicies.security.istio.io', 'servers.policy.linkerd.io', 'meshtlsauthentications.policy.linkerd.io', 'authorizationpolicies.policy.linkerd.io')) {
    if ($crds -and $type -in @($crds.items | ForEach-Object { $_.metadata.name })) {
        # Include mesh-wide policies as well as namespace/workload overrides.
        $resources = Read-Resource -ResourceArgs @('get', $type, '--all-namespaces', '-o', 'json') -Optional
        foreach ($policy in $resources.items) {
            @{
                type = $type
                namespace = $policy.metadata.namespace
                name = $policy.metadata.name
                selector = $policy.spec.selector
                mtls = $policy.spec.mtls
                portLevelMtls = $policy.spec.portLevelMtls
                outboundTlsMode = $policy.spec.trafficPolicy.tls.mode
                outboundPortTlsModes = @($policy.spec.trafficPolicy.portLevelSettings | ForEach-Object { @{ port = $_.port; mode = $_.tls.mode } })
                action = $policy.spec.action
                ruleCount = @($policy.spec.rules).Count
            }
        }
    }
}
@{
    context = $Context
    namespace = $Namespace
    namespaceMeshLabels = @{
        'istio-injection' = ($namespaceObject.metadata.labels ?? @{})['istio-injection']
        'istio.io/rev' = ($namespaceObject.metadata.labels ?? @{})['istio.io/rev']
        'istio.io/dataplane-mode' = ($namespaceObject.metadata.labels ?? @{})['istio.io/dataplane-mode']
        'linkerd.io/inject' = ($namespaceObject.metadata.annotations ?? @{})['linkerd.io/inject']
    }
    workloads = @($workloads)
    meshPolicies = @($policies)
    unavailableReads = @($unavailable)
    conclusion = 'Inventory only. Ports, annotations and sidecars do not prove TLS enforcement or the Kubernetes API audience. Confirm effective policy, certificate trust and actual connections. Unavailable reads do not prove resources are absent.'
} | ConvertTo-Json -Depth 15

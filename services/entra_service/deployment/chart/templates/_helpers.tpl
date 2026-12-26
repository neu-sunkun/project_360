{{/* Deliberate development exception; runtime repeats namespace and origin checks. */}}
{{- define "serviceAuth.validate" -}}
{{- $auth := .Values.serviceAuth | default dict -}}
{{- if $auth.enabled -}}
{{- $transport := $auth.transport | default "tls" -}}
{{- if not (has $transport (list "tls" "mesh" "insecure-http-test")) -}}
{{- fail "serviceAuth.transport must be tls, mesh or explicitly enabled insecure-http-test" -}}
{{- end -}}
{{- $url := required "serviceAuth.gatewayUrl is required" $auth.gatewayUrl -}}
{{- if not (or (hasPrefix "https://" $url) (and (has $transport (list "mesh" "insecure-http-test")) (hasPrefix "http://" $url))) -}}
{{- fail "serviceAuth.gatewayUrl requires HTTPS or explicitly configured alternate transport" -}}
{{- end -}}
{{- if eq $transport "insecure-http-test" -}}
{{- $test := $auth.httpTest | default dict -}}
{{- if ne .Release.Namespace "dev" -}}
{{- fail "insecure-http-test requires namespace dev" -}}
{{- end -}}
{{- $origins := required "serviceAuth.httpTest.allowedOrigins is required" $test.allowedOrigins -}}
{{- if gt (len $origins) 10 -}}{{- fail "At most ten HTTP test origins are permitted" -}}{{- end -}}
{{- range $origin := $origins -}}
{{- if not (regexMatch "^http://[A-Za-z0-9.-]+:[0-9]+$" $origin) -}}
{{- fail "HTTP test origins must be exact http://hostname:port values" -}}
{{- end -}}
{{- end -}}
{{- if and (hasPrefix "http://" $url) (not (has (trimSuffix "/" $url) $origins)) -}}
{{- fail "serviceAuth.gatewayUrl is outside the HTTP test origin allowlist" -}}
{{- end -}}
{{- end -}}
{{- end -}}
{{- end -}}

{{- define "serviceAuth.env" -}}
{{- $auth := .Values.serviceAuth | default dict -}}
{{- if $auth.enabled }}
{{- $lookup := $auth.directoryLookup | default dict }}
- { name: SERVICE_AUTH_ISSUER, value: {{ required "serviceAuth.issuer is required" $auth.issuer | quote }} }
- { name: SERVICE_AUTH_GATEWAY_URL, value: {{ $auth.gatewayUrl | quote }} }
- { name: SERVICE_AUTH_TRANSPORT, value: {{ $auth.transport | default "tls" | quote }} }
- { name: DIRECTORY_LOOKUP_CALLER_SERVICE, value: {{ required "serviceAuth.directoryLookup.callerService is required" $lookup.callerService | quote }} }
- { name: DIRECTORY_LOOKUP_CALLER_WORKLOAD, value: {{ required "serviceAuth.directoryLookup.callerWorkload is required" $lookup.callerWorkload | quote }} }
{{- if eq ($auth.transport | default "tls") "insecure-http-test" }}
- name: SERVICE_AUTH_HTTP_TEST_NAMESPACE
  valueFrom: { fieldRef: { fieldPath: metadata.namespace } }
- { name: SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS, value: {{ join "," $auth.httpTest.allowedOrigins | quote }} }
{{- end }}
{{- end }}
{{- end -}}

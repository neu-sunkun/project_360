{{- define "dev.labels" -}}
app.kubernetes.io/part-of: workflow-platform
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{- define "dev.image" -}}
{{ required "registry is required (set by dev-deploy-script)" .root.Values.registry }}/{{ .image.repository }}:{{ required (printf "an image tag is required for %s" .image.repository) .image.tag }}
{{- end }}

{{/*
Pod security as OpenShift's restricted SCC applies it on ROSA: an arbitrary non-root UID with group 0. An image
that only works as its built-in user then fails in dev, not in UAT.
*/}}
{{- define "dev.rosaPodSecurity" -}}
runAsNonRoot: true
runAsUser: {{ .Values.rosaLike.uid | int64 }}
runAsGroup: 0
fsGroup: {{ .Values.rosaLike.uid | int64 }}
{{- end }}

{{/* Restricted container settings shared by every pod in this chart. */}}
{{- define "dev.containerSecurity" -}}
allowPrivilegeEscalation: false
readOnlyRootFilesystem: true
capabilities:
  drop: ["ALL"]
seccompProfile:
  type: RuntimeDefault
{{- end }}

{{/* Deliberate development exception; runtime repeats namespace and origin checks. */}}
{{- define "serviceAuth.validateHttpTest" -}}
{{- $auth := .Values.serviceAuth | default dict -}}
{{- if eq ($auth.transport | default "tls") "insecure-http-test" -}}
{{- $test := $auth.httpTest | default dict -}}
{{- if or (not $auth.enabled) (ne .Release.Namespace "dev") -}}
{{- fail "insecure-http-test requires serviceAuth.enabled and namespace dev" -}}
{{- end -}}
{{- $origins := required "serviceAuth.httpTest.allowedOrigins is required" $test.allowedOrigins -}}
{{- if gt (len $origins) 10 -}}{{- fail "At most ten HTTP test origins are permitted" -}}{{- end -}}
{{- range $origin := $origins -}}
{{- if not (regexMatch "^http://[A-Za-z0-9.-]+:[0-9]+$" $origin) -}}
{{- fail "HTTP test origins must be exact http://hostname:port values" -}}
{{- end -}}
{{- end -}}
{{- end -}}
{{- end -}}

{{- define "serviceAuth.httpTestEnv" -}}
{{- $auth := .Values.serviceAuth | default dict -}}
{{- if eq ($auth.transport | default "tls") "insecure-http-test" }}
- name: SERVICE_AUTH_HTTP_TEST_NAMESPACE
  valueFrom: { fieldRef: { fieldPath: metadata.namespace } }
- { name: SERVICE_AUTH_HTTP_TEST_ALLOWED_ORIGINS, value: {{ join "," $auth.httpTest.allowedOrigins | quote }} }
{{- end -}}
{{- end -}}

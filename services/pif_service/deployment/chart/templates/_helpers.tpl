{{- define "dev.labels" -}}
app.kubernetes.io/part-of: pif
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

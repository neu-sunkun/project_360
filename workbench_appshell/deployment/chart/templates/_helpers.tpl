{{- define "wb.labels" -}}
app.kubernetes.io/part-of: workbench
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{- define "wb.image" -}}
{{ required "registry is required (set by dev-deploy-script)" .root.Values.registry }}/{{ .image.repository }}:{{ required (printf "an image tag is required for %s" .image.repository) .image.tag }}
{{- end }}

{{/* Restricted container settings shared by every pod in this chart. */}}
{{- define "wb.containerSecurity" -}}
allowPrivilegeEscalation: false
capabilities:
  drop: ["ALL"]
seccompProfile:
  type: RuntimeDefault
{{- end }}

{{/*
Pod security for the workbench's own components, as OpenShift's restricted SCC runs them on ROSA: an arbitrary
non-root UID with group 0. An image that only works as its built-in user then fails in dev, not in UAT.
*/}}
{{- define "wb.rosaPodSecurity" -}}
runAsNonRoot: true
runAsUser: {{ .Values.rosaLike.uid | int64 }}
runAsGroup: 0
fsGroup: {{ .Values.rosaLike.uid | int64 }}
{{- end }}

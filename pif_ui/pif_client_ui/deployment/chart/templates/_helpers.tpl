{{- define "pifClient.labels" -}}
app.kubernetes.io/part-of: pif
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{- define "pifClient.image" -}}
{{ required "registry is required (set by the pipeline)" .Values.registry }}/{{ .Values.image.repository }}:{{ required "image.tag is required (set by the pipeline)" .Values.image.tag }}
{{- end }}

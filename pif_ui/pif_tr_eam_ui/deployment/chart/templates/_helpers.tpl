{{- define "pifPortals.labels" -}}
app.kubernetes.io/part-of: pif
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

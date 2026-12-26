{{/*
pod.scheduling: the node selector and tolerations every pod in this chart carries. The EKS application node pool
is labelled and tainted workload-tier=application:NoSchedule, so a pod without both stays Pending. Set them in
values.yaml; an environment may override either with an empty value. Argument: the chart's .Values.
*/}}
{{- define "pod.scheduling" -}}
{{- with .nodeSelector }}
nodeSelector:
{{- toYaml . | nindent 2 }}
{{- end }}
{{- with .tolerations }}
tolerations:
{{- toYaml . | nindent 2 }}
{{- end }}
{{- end -}}

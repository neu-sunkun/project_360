{{- define "dev.labels" -}}
app.kubernetes.io/part-of: notification
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/* Serving pods and the separate migration Job must use the same database. */}}
{{- define "dev.databaseUrl" -}}
{{- $db := .Values.database -}}
{{- $host := required "database.host is required" $db.host -}}
{{- $name := required "database.name is required" $db.name -}}
{{- if not (regexMatch "^[A-Za-z0-9.-]+$" $host) -}}
{{- fail "database.host must be a hostname without URL credentials" -}}
{{- end -}}
{{- if not (regexMatch "^[A-Za-z_][A-Za-z0-9_]*$" $name) -}}
{{- fail "database.name must be a PostgreSQL database identifier" -}}
{{- end -}}
{{- printf "jdbc:aws-wrapper:postgresql://%s:%v/%s?sslmode=verify-full&sslrootcert=/app/rds-global-bundle.pem" $host $db.port $name -}}
{{- end -}}

{{- define "dev.image" -}}
{{ required "registry is required (set by dev-deploy-script)" .root.Values.registry }}/{{ .image.repository }}:{{ required (printf "an image tag is required for %s" .image.repository) .image.tag }}
{{- end }}

{{/* Restricted container settings shared by every pod in this chart. */}}
{{- define "dev.containerSecurity" -}}
allowPrivilegeEscalation: false
capabilities:
  drop: ["ALL"]
seccompProfile:
  type: RuntimeDefault
{{- end }}

{{/* The AWS account ID, taken from the ECR registry host (<account>.dkr.ecr.<region>.amazonaws.com). */}}
{{- define "dev.accountId" -}}
{{ required "registry must be an ECR host to derive the AWS account ID" (regexFind "^[0-9]{12}" .Values.registry) }}
{{- end }}

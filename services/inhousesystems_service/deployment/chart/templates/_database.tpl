{{- define "database.env" -}}
{{- $db := .Values.database -}}
{{- $default := required "database.host is required (the pipeline sets it from the RDS endpoint)" $db.host | toString -}}
{{- $hosts := $db.hosts | default dict -}}
{{- $schemas := $db.schemas | default dict -}}
{{- if not (regexMatch "^[0-9]+$" (toString $db.port)) -}}
{{- fail "database.port must be a number" -}}
{{- end -}}
{{- $prefix := toString .Values.rolePrefix -}}
{{- if not (regexMatch "^((dev|uat|prod)_)?$" $prefix) }}{{ fail "rolePrefix must be empty, dev_, uat_ or prod_" }}{{ end -}}
{{- $caFile := required "database.sslRootCert is required" $db.sslRootCert -}}
{{- range $db.connections }}
{{- if not (and (regexMatch "^[A-Z_][A-Z0-9_]*$" .env) (regexMatch "^[a-z_][a-z0-9_]*$" .name)) -}}
{{- fail "each database.connections entry needs env and name as plain identifiers" -}}
{{- end -}}
{{- $host := get $hosts .name | default $default | toString -}}
{{- $schema := get $schemas .name | default "" | toString -}}
{{- if not (regexMatch "^([a-z_][a-z0-9_]*)?$" $schema) }}{{ fail "database.schemas entries must be plain schema names" }}{{ end -}}
{{- if not (regexMatch "^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$" $host) -}}
{{- fail "database.host and database.hosts entries must be a bare host name, without scheme, credentials, path or query" -}}
{{- end }}
- name: {{ .env }}
  value: {{ printf "postgresql://%s@%s:%v/%s?sslmode=verify-full&sslrootcert=%s%s" (printf "%s%s_role" $prefix .name) $host $db.port .name $caFile (ternary (printf "&currentSchema=%s" $schema) "" (not (empty $schema))) | quote }}
{{- end }}
{{- end -}}

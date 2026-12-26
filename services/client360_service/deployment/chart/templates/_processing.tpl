{{- define "processing.worker" -}}
{{- $p := .Values.processing -}}
- name: processing
  image: {{ required "processing.image is required" $p.image | quote }}
  command: [node, /opt/workbench/services/shared_services/daily_processing/worker.cjs]
  env:
    - {name: PROCESSING_OWNER, value: client360}
    - {name: DATABASE_AUTH, value: "iam"}
    - {name: DATABASE_ROLE_PREFIX, value: {{ .Values.rolePrefix | quote }}}
    - {name: AWS_REGION, value: {{ .Values.awsRegion | quote }}}
    - {name: AWS_EC2_METADATA_DISABLED, value: "true"}
    - {name: RDS_CA_FILE, value: /etc/database-ca/ca-bundle.pem}
    - name: GOLD_PUBLICATION_DATABASE_URL
      value: {{ printf "postgresql://%sgold_role@%s:%v/gold?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem" $.Values.rolePrefix (required "GOLD_PUBLICATION_DATABASE_URL host is required" $p.goldHost) $.Values.database.port | quote }}
    - name: CLIENT360_COPY_DATABASE_URL
      value: {{ printf "postgresql://%scentralised_address_role@%s:%v/centralised_address?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem" $.Values.rolePrefix (required "CLIENT360_COPY_DATABASE_URL host is required" $.Values.database.host) $.Values.database.port | quote }}
    - {name: REDSHIFT_SSL, value: "true"}
    - {name: REDSHIFT_SSL_CA_FILE, value: /etc/database-ca/ca-bundle.pem}
    - {name: REDSHIFT_PORT, value: {{ $p.redshiftPort | quote }}}
    {{- range $key := list "REDSHIFT_HOST" "REDSHIFT_DATABASE" "REDSHIFT_USERNAME" "REDSHIFT_PASSWORD" }}
    - name: {{ $key }}
      valueFrom:
        secretKeyRef: {name: {{ $p.redshiftSecret | quote }}, key: {{ $key }}}
    {{- end }}
  resources:
    requests: {cpu: 100m, memory: 128Mi}
    limits: {cpu: "1", memory: 768Mi}
  securityContext:
    allowPrivilegeEscalation: false
    readOnlyRootFilesystem: true
    capabilities: {drop: [ALL]}
  volumeMounts:
    - {name: processing-ca, mountPath: /etc/database-ca, readOnly: true}
    - {name: processing-tmp, mountPath: /tmp}
{{- end -}}

{{- define "processing.worker" -}}
{{- $p := .Values.processing -}}
- name: processing
  image: {{ required "processing.image is required" $p.image | quote }}
  command: [node, /opt/workbench/services/shared_services/daily_processing/worker.cjs]
  env:
    - {name: PROCESSING_OWNER, value: mastersearch}
    - {name: DATABASE_AUTH, value: "iam"}
    - {name: DATABASE_ROLE_PREFIX, value: {{ .Values.rolePrefix | quote }}}
    - {name: AWS_REGION, value: {{ .Values.awsRegion | quote }}}
    - {name: AWS_EC2_METADATA_DISABLED, value: "true"}
    - {name: RDS_CA_FILE, value: /etc/database-ca/ca-bundle.pem}
    - name: GOLD_PUBLICATION_DATABASE_URL
      value: {{ printf "postgresql://%sgold_role@%s:%v/gold?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem" $.Values.rolePrefix (required "GOLD_PUBLICATION_DATABASE_URL host is required" $p.goldHost) $.Values.database.port | quote }}
    - name: MASTERSEARCH_COPY_DATABASE_URL
      value: {{ printf "postgresql://%smastersearch_role@%s:%v/mastersearch?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem" $.Values.rolePrefix (required "MASTERSEARCH_COPY_DATABASE_URL host is required" $.Values.database.host) $.Values.database.port | quote }}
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

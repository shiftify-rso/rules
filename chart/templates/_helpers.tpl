{{- define "rules.labels" -}}
{{ include "rules.selectorLabels" . }}
app.kubernetes.io/part-of: shiftify
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version }}
{{- end }}

{{/* component: the database Jobs (charts/service-db) are also named rules */}}
{{- define "rules.selectorLabels" -}}
app.kubernetes.io/name: rules
app.kubernetes.io/component: api
{{- end }}

{{- define "rules.image" -}}
{{- if .Values.image.digest -}}
{{ .Values.image.repository }}@{{ .Values.image.digest }}
{{- else -}}
{{ .Values.image.repository }}:{{ .Values.image.tag | default .Chart.AppVersion }}
{{- end -}}
{{- end }}

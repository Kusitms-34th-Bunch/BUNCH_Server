#!/usr/bin/env sh
set -eu

# CI prepares .env from the example; never render the interpolated configuration.
deploy_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
compose() {
  docker compose --project-name bunch-monitoring-check \
    --env-file "$deploy_dir/.env" -f "$deploy_dir/compose.yaml" "$@"
}

compose config --quiet
# These one-shot validators start no application, storage, or notification service.
# Bind mounts avoid creating deployment data volumes during CI validation.
alloy_image=$(compose config --images alloy)
prometheus_image=$(compose config --images prometheus)
for config_dir in "$deploy_dir/monitoring" "$deploy_dir/blue-green/monitoring"; do
  docker run --rm -e MONITORING_ENVIRONMENT=test \
    -v "$config_dir/config.alloy:/etc/alloy/config.alloy:ro" \
    "$alloy_image" validate /etc/alloy/config.alloy
  docker run --rm --entrypoint /bin/promtool \
    -v "$config_dir/prometheus.yaml:/etc/prometheus/prometheus.yaml:ro" \
    "$prometheus_image" check config /etc/prometheus/prometheus.yaml
done
docker run --rm \
  -v "$deploy_dir/monitoring/loki.yaml:/etc/loki/config.yaml:ro" \
  "$(compose config --images loki)" -config.file=/etc/loki/config.yaml -verify-config=true
printf '%s\n' 'Monitoring configuration checks passed.'

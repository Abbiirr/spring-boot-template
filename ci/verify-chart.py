#!/usr/bin/env python3
"""Verify Helm rendering without contacting a Kubernetes cluster."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CHART = ROOT / "deploy/chart"
PRODUCTION = ROOT / "deploy/production.example.yaml"
OPTIONAL = ROOT / "deploy/optional.example.yaml"
RELEASE = "tasks"


def helm(*args, failure=None):
    result = subprocess.run(["helm", *map(str, args)], cwd=ROOT, text=True,
                            capture_output=True, timeout=60, check=False)
    if failure is None:
        if result.returncode:
            raise RuntimeError("Helm failed: " + result.stderr.strip())
    elif result.returncode == 0 or failure not in result.stderr:
        raise AssertionError(f"Expected Helm failure containing {failure!r}: {result.stderr.strip()}")
    return result.stdout


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def render(chart, values, extra=(), probe=False, failure=None):
    args = ["template", RELEASE, chart]
    for value in values:
        args += ["-f", value]
    args += list(extra)
    if probe:
        args += ["--show-only", "templates/verification.yaml"]
    return helm(*args, failure=failure)


def objects(chart, values, extra=()):
    output = render(chart, values, extra, probe=True)
    lines = [line.strip().removeprefix("objects.json: ") for line in output.splitlines()
             if line.strip().startswith("objects.json: ")]
    require(len(lines) == 1, "Missing Helm verification output")
    return json.loads(json.loads(lines[0]))


def check_resources(resources, auth, optional):
    require(len(resources) == 3, "Expected three resources")
    by_kind = {resource.get("kind"): resource for resource in resources}
    require(set(by_kind) == {"ConfigMap", "Deployment", "Service"}, "Unexpected resource kinds")
    for resource in resources:
        require(resource["metadata"]["name"] == RELEASE, "Unexpected resource name")
    config = by_kind["ConfigMap"]["data"]
    require(config["AUTH_ENABLED"] == auth, "Incorrect authentication setting")
    require(config.get("DB_URL", "").startswith("jdbc:"), "Missing database URL")
    if auth == "true":
        for key in ("JWT_ISSUER", "JWT_JWKS_URI", "JWT_AUDIENCE"):
            require(bool(config.get(key)), f"Missing {key}")
    for key in ("DB_PASSWORD", "DB_USERNAME", "REDIS_PASSWORD", "RABBIT_PASSWORD",
                "RABBIT_USERNAME", "DIRECTORY_TOKEN", "SPRING_KAFKA_PROPERTIES_SASL_JAAS_CONFIG"):
        require(key not in config, f"Secret {key} leaked into ConfigMap")
    if optional:
        for key in ("REDIS_ENABLED", "KAFKA_ENABLED", "OUTBOX_ENABLED", "RABBIT_ENABLED", "JOBS_ENABLED", "SAGA_ENABLED", "DIRECTORY_ENABLED"):
            require(config.get(key) == "true", f"Missing optional setting {key}")
        for key in ("REDIS_HOST", "KAFKA_BOOTSTRAP_SERVERS", "RABBIT_HOST", "DIRECTORY_BASE_URL"):
            require(bool(config.get(key)), f"Missing optional endpoint {key}")
    deployment = by_kind["Deployment"]["spec"]
    pod = deployment["template"]["spec"]
    require(pod["automountServiceAccountToken"] is False, "Service account token must be disabled")
    require(pod["securityContext"]["runAsNonRoot"] is True, "Pod must run as non-root")
    require(pod["securityContext"]["seccompProfile"]["type"] == "RuntimeDefault", "Missing seccomp profile")
    container = next(c for c in pod["containers"] if c["name"] == "api")
    security = container["securityContext"]
    require(security["runAsUser"] > 0 and security["runAsGroup"] > 0, "Invalid container identity")
    require(security["allowPrivilegeEscalation"] is False, "Privilege escalation must be disabled")
    require(security["readOnlyRootFilesystem"] is True, "Root filesystem must be read-only")
    require("ALL" in security["capabilities"]["drop"], "Capabilities must be dropped")
    require(container["image"], "Missing image")
    require(container["resources"]["requests"] and container["resources"]["limits"], "Missing resource bounds")
    for probe, path in (("startupProbe", "/actuator/health/liveness"),
                        ("readinessProbe", "/actuator/health/readiness"),
                        ("livenessProbe", "/actuator/health/liveness")):
        http = container[probe]["httpGet"]
        require(http["path"] == path and http["port"] == "http", f"Invalid {probe}")
    refs = container["envFrom"]
    require(refs[0]["configMapRef"]["name"] == RELEASE, "Incorrect ConfigMap reference")
    require(refs[1]["secretRef"]["name"], "Missing external Secret reference")
    require(any(v["name"] == "tmp" and "emptyDir" in v for v in pod["volumes"]), "Missing temporary volume")
    service = by_kind["Service"]["spec"]
    require(service["type"] == "ClusterIP", "Service must be internal")
    require(service["selector"] == deployment["selector"]["matchLabels"], "Service selector mismatch")
    require(service["ports"][0]["targetPort"] == "http", "Service target port mismatch")


def main():
    helm("lint", CHART, "-f", PRODUCTION, "-f", OPTIONAL)
    for values in ([PRODUCTION], [PRODUCTION, OPTIONAL]):
        output = render(CHART, values)
        for name in ("configmap.yaml", "deployment.yaml", "service.yaml"):
            require(f"# Source: spring-api/templates/{name}" in output, f"Missing rendered {name}")
    # Helm converts its own rendered YAML to JSON in a temporary chart copy.
    # This keeps verification dependency-free while allowing structural assertions.
    with tempfile.TemporaryDirectory(prefix="helm-verify-") as temporary:
        chart = Path(temporary) / "chart"
        shutil.copytree(CHART, chart)
        probe = """{{- $objects := list -}}
{{- range $name := list "configmap.yaml" "deployment.yaml" "service.yaml" -}}
{{- $objects = append $objects (include (print $.Template.BasePath "/" $name) $ | fromYaml) -}}
{{- end -}}
apiVersion: v1
kind: ConfigMap
metadata:
  name: verification
data:
  objects.json: {{ $objects | toJson | quote }}
"""
        (chart / "templates/verification.yaml").write_text(probe, encoding="utf-8")
        check_resources(objects(chart, [PRODUCTION]), "true", False)
        check_resources(objects(chart, [PRODUCTION, OPTIONAL]), "true", True)
        check_resources(objects(chart, [PRODUCTION], ["--set-string", "config.AUTH_ENABLED=false"]), "false", False)
        enabled = objects(chart, [PRODUCTION, OPTIONAL], [
            "--set-string", "config.AUTH_SCOPES_ENABLED=true,config.SAGA_ENABLED=true,config.OUTBOX_ENABLED=true"
        ])
        config = next(resource["data"] for resource in enabled if resource["kind"] == "ConfigMap")
        for flag in ("AUTH_SCOPES_ENABLED", "SAGA_ENABLED", "OUTBOX_ENABLED"):
            require(config.get(flag) == "true", f"Missing enabled flag {flag}")
        independent = objects(chart, [PRODUCTION], [
            "--set-string", "config.AUTH_ENABLED=false,config.SAGA_ENABLED=true"
        ])
        config = next(resource["data"] for resource in independent if resource["kind"] == "ConfigMap")
        require(config.get("SAGA_ENABLED") == "true", "Saga must work independently of Kafka")
    for setting, message in (
        ("image=", "image is required"),
        ("secretName=", "secretName is required"),
        ("config.DB_URL=", "DB_URL is required"),
        ("config.JWT_ISSUER=", "JWT_ISSUER is required"),
        ("config.JWT_JWKS_URI=", "JWT_JWKS_URI is required"),
        ("config.JWT_AUDIENCE=", "JWT_AUDIENCE is required"),
        ("config.AUTH_ENABLED=invalid", "AUTH_ENABLED must be true or false"),
        ("config.SWAGGER_ENABLED=invalid", "SWAGGER_ENABLED must be true or false"),
        ("config.REDIS_ENABLED=invalid", "REDIS_ENABLED must be true or false"),
        ("config.KAFKA_ENABLED=invalid", "KAFKA_ENABLED must be true or false"),
        ("config.RABBIT_ENABLED=invalid", "RABBIT_ENABLED must be true or false"),
        ("config.JOBS_ENABLED=invalid", "JOBS_ENABLED must be true or false"),
        ("config.DIRECTORY_ENABLED=invalid", "DIRECTORY_ENABLED must be true or false"),
        ("config.AUTH_SCOPES_ENABLED=invalid", "AUTH_SCOPES_ENABLED must be true or false"),
        ("config.SAGA_ENABLED=invalid", "SAGA_ENABLED must be true or false"),
        ("config.OUTBOX_ENABLED=invalid", "OUTBOX_ENABLED must be true or false"),
        ("config.AUTH_ENABLED=false,config.AUTH_SCOPES_ENABLED=true", "AUTH_SCOPES_ENABLED requires AUTH_ENABLED=true"),
        ("config.OUTBOX_ENABLED=true", "OUTBOX_ENABLED requires KAFKA_ENABLED=true"),
        ("config.REDIS_ENABLED=true", "Redis host or URL is required"),
        ("config.KAFKA_ENABLED=true", "Kafka bootstrap servers are required"),
        ("config.RABBIT_ENABLED=true", "RabbitMQ host or addresses are required"),
        ("config.DIRECTORY_ENABLED=true", "DIRECTORY_BASE_URL is required"),
        ("config.DB_PASSWORD=example", "DB_PASSWORD must be supplied through the external Secret"),
        ("config.RABBIT_PASSWORD=example", "RABBIT_PASSWORD must be supplied through the external Secret"),
    ):
        render(CHART, [PRODUCTION], ["--set-string", setting], failure=message)
    print("Helm chart verification passed")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, AssertionError, RuntimeError, subprocess.SubprocessError) as exc:
        print(f"Helm chart verification failed: {exc}", file=sys.stderr)
        sys.exit(1)

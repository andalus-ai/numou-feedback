#!/usr/bin/env bash
set -Eeuo pipefail

# Run from any directory. The host workspace must contain:
#   core/framework/pom.xml
#   the numou-feedback checkout (this script's parent repository)
#
# The full Survey/host composition must already be available to Maven through
# the host reactor or the configured snapshot repository.

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
FEEDBACK_DIR="$(cd -- "${SCRIPT_DIR}/.." && pwd)"
WORKSPACE_ROOT="${NUMOU_WORKSPACE_ROOT:-}"

fail() {
  printf 'ERROR: %s\n' "$*" >&2
  exit 1
}

[[ -n "$WORKSPACE_ROOT" ]] || fail "Set NUMOU_WORKSPACE_ROOT to the root of the Numou workspace."
WORKSPACE_ROOT="$(cd -- "$WORKSPACE_ROOT" 2>/dev/null && pwd)" || fail "Workspace root does not exist."
[[ -f "$WORKSPACE_ROOT/core/framework/pom.xml" ]] || fail "Missing host parent: $WORKSPACE_ROOT/core/framework/pom.xml"
[[ -f "$FEEDBACK_DIR/pom.xml" ]] || fail "Missing Feedback reactor POM: $FEEDBACK_DIR/pom.xml"
EXPECTED_FRAMEWORK_DIR="$(cd -- "$FEEDBACK_DIR/../core/framework" 2>/dev/null && pwd)" || fail "Feedback must be a sibling of core/framework in the host workspace."
[[ "$EXPECTED_FRAMEWORK_DIR" == "$WORKSPACE_ROOT/core/framework" ]] || fail "Feedback checkout is not located beside the configured host core/framework directory."

command -v java >/dev/null 2>&1 || fail "Java is required."
command -v mvn >/dev/null 2>&1 || fail "Maven is required."
command -v docker >/dev/null 2>&1 || fail "Docker CLI is required for PostgreSQL Testcontainers verification."

JAVA_VERSION="$(java -XshowSettings:properties -version 2>&1 | awk -F'= ' '/java.specification.version =/ {print $2; exit}')"
[[ "$JAVA_VERSION" =~ ^[0-9]+$ ]] || fail "Unable to determine Java specification version."
(( JAVA_VERSION >= 21 )) || fail "Quarkus 4 requires Java 21+; detected Java $JAVA_VERSION."

docker info >/dev/null 2>&1 || fail "Docker daemon is unavailable. Required PostgreSQL integration tests must not be skipped."

printf 'Host workspace: %s\n' "$WORKSPACE_ROOT"
printf 'Feedback checkout: %s\n' "$FEEDBACK_DIR"
printf 'Java: %s\n' "$JAVA_VERSION"
mvn --version
printf '\nRunning complete Feedback Maven reactor with tests enabled...\n'
mvn -B -ntp -f "$FEEDBACK_DIR/pom.xml" -DskipTests=false verify

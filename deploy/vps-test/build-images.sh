#!/usr/bin/env bash
# Build image Docker cho bản test VPS và (tùy chọn) push lên GHCR.
#
# Chạy trên WSL/máy build, KHÔNG chạy trên VPS:
#   ./deploy/vps-test/build-images.sh                 # build local
#   PUSH=1 ./deploy/vps-test/build-images.sh          # build + push GHCR (cần docker login ghcr.io trước)
#   REGISTRY=ghcr.io/nimwy/remote-job-platform TAG=vps-test ./deploy/vps-test/build-images.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
REGISTRY="${REGISTRY:-ghcr.io/nimwy/remote-job-platform}"
TAG="${TAG:-vps-test}"
PUSH="${PUSH:-0}"

AUTH_IMAGE="${REGISTRY}/auth-service:${TAG}"
JOB_IMAGE="${REGISTRY}/job-service:${TAG}"
FRONTEND_IMAGE="${REGISTRY}/frontend:${TAG}"

echo "==> Build auth-service: ${AUTH_IMAGE}"
docker build \
  -t "${AUTH_IMAGE}" \
  "${ROOT}/services/auth-service"

echo "==> Build job-service: ${JOB_IMAGE}"
docker build \
  -t "${JOB_IMAGE}" \
  "${ROOT}/services/job-service"

echo "==> Build frontend: ${FRONTEND_IMAGE}"
docker build \
  --build-arg JOB_API_URL=http://job-service:8080 \
  --build-arg AUTH_API_URL=http://auth-service:8081 \
  -t "${FRONTEND_IMAGE}" \
  "${ROOT}/frontend"

if [[ "${PUSH}" == "1" ]]; then
  echo "==> Push images lên ${REGISTRY}"
  docker push "${AUTH_IMAGE}"
  docker push "${JOB_IMAGE}"
  docker push "${FRONTEND_IMAGE}"
  echo "Đã push xong. Trên VPS chạy: docker compose ... pull"
else
  echo "Đã build local (chưa push). Bật PUSH=1 để push GHCR."
fi

echo "Images:"
echo "  ${AUTH_IMAGE}"
echo "  ${JOB_IMAGE}"
echo "  ${FRONTEND_IMAGE}"

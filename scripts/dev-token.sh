#!/usr/bin/env bash
# 로컬 개발용 접근 토큰을 발급한다.
#
# 서버에 개발 전용 엔드포인트를 만들지 않는 이유:
#   토큰을 찍어내는 경로가 앱에 생기면, profile 조건 하나만 잘못 걸려도 운영에 열린다.
#   대신 인가 서버가 쓰는 로컬 서명 키(var/keys)로 스크립트가 직접 서명한다.
#   API 는 그 키의 공개키(JWKS)로 검증하므로 서버 코드는 한 줄도 바뀌지 않는다.
#   서명 키 파일을 가진 사람만 만들 수 있다 — 운영의 키는 홈서버 Secret 에만 있다.
#
# 사용법:
#   ./scripts/dev-token.sh                      # DB 의 첫 사용자로 발급
#   ./scripts/dev-token.sh <user-uuid>          # 특정 사용자로 발급
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -f .env ]; then set -a; . ./.env; set +a; fi

# 로컬 프로필이 가리키는 키와 같은 파일이다(application-local.yaml).
SIGNING_KEY="${SIGNING_KEY:-var/keys/authserver-signing-key.pem}"
[ -f "$SIGNING_KEY" ] || {
  echo "  서명 키가 없다: $SIGNING_KEY — 만드는 명령은 docs/development.md 의 '환경변수' 절에 있다." >&2; exit 1
}
ISSUER="${AUTH_ISSUER:-https://workbench.local}"
AUDIENCE="${AUTH_AUDIENCE:-workbench-api}"

USER_UUID="${1:-}"
if [ -z "$USER_UUID" ]; then
  USER_UUID=$(docker exec personal-ai-workbench-postgres \
    psql -U "${POSTGRES_USER:-workbench}" -d "${POSTGRES_DB:-personal_ai_workbench}" \
    -tAc "select uuid from users order by id limit 1" 2>/dev/null | tr -d '[:space:]')
  [ -n "$USER_UUID" ] || {
    echo "  사용자가 없다. 먼저 http://localhost:8080 에서 한 번 로그인한다." >&2; exit 1
  }
fi

python3 - "$USER_UUID" "$ISSUER" "$AUDIENCE" "$SIGNING_KEY" <<'PY'
import base64, hashlib, json, re, subprocess, sys, time, uuid

user_uuid, issuer, audience, key = sys.argv[1:5]
now = int(time.time())

def b64(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()

def part(obj) -> str:
    return b64(json.dumps(obj, separators=(",", ":")).encode())

def openssl(*args: str, data: bytes | None = None) -> bytes:
    return subprocess.run(["openssl", *args], input=data, capture_output=True, check=True).stdout

# kid 는 인가 서버와 같게 공개키의 지문(RFC 7638)으로 만든다 — JWKS 에서 이 토큰의 공개키를 찾는 이름이다.
modulus = openssl("rsa", "-in", key, "-noout", "-modulus").decode().split("=", 1)[1].strip()
exponent = int(re.search(r"publicExponent: (\d+)", openssl("rsa", "-in", key, "-noout", "-text").decode()).group(1))
jwk = {
    "e": b64(exponent.to_bytes((exponent.bit_length() + 7) // 8, "big")),
    "kty": "RSA",
    "n": b64(bytes.fromhex(modulus)),
}
kid = b64(hashlib.sha256(json.dumps(jwk, separators=(",", ":"), sort_keys=True).encode()).digest())

# 인가 서버가 발급하는 접근 토큰과 같은 claim 이어야 검증을 통과한다.
header = part({"alg": "RS256", "typ": "JWT", "kid": kid})
payload = part({
    "iss": issuer,
    "sub": user_uuid,
    "aud": [audience],          # 인가 서버가 리스트로 발급하므로 맞춘다
    "iat": now,
    "exp": now + 900,           # 15분. 인가 서버의 access-token-ttl 과 같다
    "jti": str(uuid.uuid4()),
})
signing_input = f"{header}.{payload}".encode()
signature = openssl("dgst", "-sha256", "-sign", key, data=signing_input)
print(f"{header}.{payload}.{b64(signature)}")
PY

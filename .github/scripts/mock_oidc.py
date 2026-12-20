"""Minimal OIDC issuer for the native-image smoke test.

Serves /.well-known/openid-configuration and a JWKS for a freshly generated RSA key,
and writes one signed access token to the path given as argv[2], so the native image's
JWT resource-server config can be exercised without the real identity provider.

Usage: python mock_oidc.py <port> <token-out-path>
"""
import base64
import json
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import jwt
from cryptography.hazmat.primitives.asymmetric import rsa

PORT = int(sys.argv[1])
TOKEN_PATH = sys.argv[2]
ISSUER = f"http://localhost:{PORT}"
KID = "smoke-test"

key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
numbers = key.public_key().public_numbers()


def b64(n: int) -> str:
    raw = n.to_bytes((n.bit_length() + 7) // 8, "big")
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


JWKS = {"keys": [{"kty": "RSA", "use": "sig", "alg": "RS256", "kid": KID, "n": b64(numbers.n), "e": b64(numbers.e)}]}
DISCOVERY = {
    "issuer": ISSUER,
    "jwks_uri": f"{ISSUER}/jwks",
    "authorization_endpoint": f"{ISSUER}/authorize",
    "token_endpoint": f"{ISSUER}/token",
    "response_types_supported": ["code"],
    "subject_types_supported": ["public"],
    "id_token_signing_alg_values_supported": ["RS256"],
}

now = int(time.time())
token = jwt.encode(
    {"iss": ISSUER, "sub": "native-smoke-test", "aud": "spring-notes", "iat": now, "nbf": now, "exp": now + 3600},
    key,
    algorithm="RS256",
    headers={"kid": KID},
)
with open(TOKEN_PATH, "w") as f:
    f.write(token)


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        path = "/" + self.path.lstrip("/")
        body = {
            "/.well-known/openid-configuration": DISCOVERY,
            "/.well-known/oauth-authorization-server": DISCOVERY,
            "/jwks": JWKS,
        }.get(path)
        if body is None:
            self.send_response(404)
            self.end_headers()
            return
        payload = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)


ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()

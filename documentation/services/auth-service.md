# Auth service

[Developer home](../README.md) | [Security model](../architecture/security.md) | [HTTP API](../api-contract.md#5-authentication-endpoints) | [Known gaps](../known-gaps.md)

**Does:** login, token refresh, logout, password change, and service tokens.

**Owns:** users and refresh tokens in the `auth` schema.

## How it works

- **Login** checks the bcrypt hash and returns an access token and a refresh token.
- **Refresh** replaces the refresh token on every use. Only a SHA-256 hash of it is stored.
- **Logout and password change** revoke refresh tokens. Access tokens stay valid until they expire (1 hour by default).
- **Service tokens** are for machines, not browsers. See [service-to-service calls](../architecture/security.md#service-to-service-calls).

Other services never call auth-service to validate a token. They verify the signature themselves with the shared `APP_JWT_SECRET`.

There is no registration endpoint. The migration seeds two [test accounts](../local-development.md#test-accounts), in every environment: remove them or change their passwords before any shared deployment ([GAP-03](../known-gaps.md#gap-03)).

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Session endpoints | [AuthController](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/controller/AuthController.java), [AuthService](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/service/AuthService.java) | [AuthControllerIntegrationTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/controller/AuthControllerIntegrationTest.java), [AuthServiceTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/service/AuthServiceTest.java) |
| Token claims or lifetime | [JwtService](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/service/JwtService.java), [auth-service.yml](../../backend-config/auth-service.yml) | [JwtServiceTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/service/JwtServiceTest.java) |
| Service identity | [ClientCredentialsService](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/service/ClientCredentialsService.java) | [AuthControllerAuditTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/controller/AuthControllerAuditTest.java) |
| Browser session | [Angular auth service](../../frontend/src/app/core/services/auth.service.ts) | [auth.service.spec.ts](../../frontend/src/app/core/services/auth.service.spec.ts) |

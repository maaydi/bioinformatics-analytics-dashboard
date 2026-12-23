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

There is no registration endpoint, and a new database has no accounts. On your own machine, enable the [test accounts](../local-development.md#test-accounts). Everywhere else, create the first admin as shown below.

## Create the first admin

Until there is a user management feature, accounts are created in the database.

1. Generate a bcrypt hash. The command asks for the password, so it does not end up in your shell history:

   ```powershell
   docker run --rm -it httpd:2.4-alpine htpasswd -nBC 12 <username>
   ```

2. Open `psql` on the primary database, for example with `docker compose exec postgres psql -U <user> -d <database>`.
3. At the `psql` prompt, insert the account. Use only the part of the output after `<username>:` as the hash:

   ```sql
   INSERT INTO auth.app_user (username, password, role) VALUES ('<username>', '<hash>', 'ROLE_ADMIN');
   ```

Use `ROLE_USER` for an account without admin rights. The person can then change their password in the application.

## Where to change and test

| Change | Entry point | Test |
|---|---|---|
| Session endpoints | [AuthController](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/controller/AuthController.java), [AuthService](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/service/AuthService.java) | [AuthControllerIntegrationTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/controller/AuthControllerIntegrationTest.java), [AuthServiceTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/service/AuthServiceTest.java) |
| Token claims or lifetime | [JwtService](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/service/JwtService.java), [auth-service.yml](../../backend-config/auth-service.yml) | [JwtServiceTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/service/JwtServiceTest.java) |
| Service identity | [ClientCredentialsService](../../backend/services/auth-service/src/main/java/com/bioinformatics/authservice/service/ClientCredentialsService.java) | [AuthControllerAuditTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/controller/AuthControllerAuditTest.java) |
| Test accounts | [afterMigrate__test_accounts.sql](../../backend/services/auth-service/src/main/resources/db/dev/afterMigrate__test_accounts.sql) | [TestAccountsMigrationTest](../../backend/services/auth-service/src/test/java/com/bioinformatics/authservice/migration/TestAccountsMigrationTest.java) |
| Browser session | [Angular auth service](../../frontend/src/app/core/services/auth.service.ts) | [auth.service.spec.ts](../../frontend/src/app/core/services/auth.service.spec.ts) |

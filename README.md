# Spring Boot JWT login + registration + PostgreSQL + Docker Compose

A runnable backend starter using **Java 21**, **Spring Boot 3.5.16**, **Spring Security**, **PostgreSQL 17**, **Redis 7**, and signed **HS256 JWT**. Passwords are stored as BCrypt hashes.

## Routes
- `POST /api/auth/register`: create account; 201 or 409 on duplicate email.
- `POST /api/auth/login`: verify credentials; return a 30-minute bearer token.
- `GET /api/me`: requires `Authorization: Bearer <token>`; returns authenticated email.

## Start with Docker Desktop (Windows 11 PowerShell)
1. Extract ZIP and open PowerShell in this project's directory.
2. Create your environment file:
   ```powershell
   Copy-Item .env.example .env
   ```
3. Generate a new base64 secret in PowerShell:
   ```powershell
   $bytes = New-Object byte[] 32
   [System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
   [Convert]::ToBase64String($bytes)
   ```
   Copy the output to `JWT_SECRET=` in `.env`. Replace `DB_PASSWORD` there with your own strong password.
4. Run:
   ```powershell
   docker compose up --build -d
   docker compose logs -f app
   ```
5. Test in **a new PowerShell window**:
   ```powershell
   $body = @{ email = 'test@example.com'; password = 'TestPass123!' } | ConvertTo-Json
   Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/auth/register -ContentType 'application/json' -Body $body
   $login = Invoke-RestMethod -Method Post -Uri http://localhost:8080/api/auth/login -ContentType 'application/json' -Body $body
   $login.accessToken
   Invoke-RestMethod -Uri http://localhost:8080/api/me -Headers @{ Authorization = "Bearer $($login.accessToken)" }
   ```
6. Stop: `docker compose down`. To **erase stored users too**: `docker compose down -v`.

## Run locally with Maven instead
Start the database and Redis with `docker compose up -d db redis` after setting `.env`.
In the same PowerShell window where you run Maven set `JWT_SECRET` from the `.env` file, e.g. `$env:JWT_SECRET = '<paste-generated-secret>'`, and make the database password match `DB_PASSWORD` (default in application.yml is `local_dev_password`; override as `$env:DB_PASSWORD = '<your-password>'`). Then run `mvn spring-boot:run` with Java 21.

## Design and security notes
- The demo uses Spring Security's OAuth2 resource-server JWT validation. Tokens are validated for signature, expiry and issuer; the database is used for signup/login.
- JWTs are not stored in the database. Logout/revocation, refresh tokens, email verification, rate limiting, password reset, and role-based access are **not implemented**.
- `/api/me` trusts the signed JWT's subject until expiry; account removal does not instantly revoke existing tokens.
- Login user lookups are cached in Redis for 10 minutes. The cache stores the email and BCrypt password hash, but never the submitted password. Compose binds Redis to `127.0.0.1` for local development; do not expose it on a public interface.
- Use HTTPS, secrets management, DB migrations, secure account lifecycle, and rate limiting before production deployment.
- `ddl-auto: update` is for learning; use migrations in production.
- `DB_PASSWORD` has a development fallback so that `docker compose up -d db` can run. Always set it explicitly in `.env` for deployments.

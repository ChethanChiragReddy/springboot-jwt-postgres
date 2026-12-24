# Spring Boot JWT Authentication

A stateless authentication API built with Java 21 and Spring Boot 3.5. It uses PostgreSQL for accounts, Redis for reset tokens, MFA challenges, and logout revocation, Spring Security for bearer-token protection, BCrypt for password hashing, and TOTP-compatible MFA.

## Author

- Chethan Chirag Reddy

## Features

- User registration and login
- HS256 JWT access tokens with issuer, expiry, and JTI claims
- Role-based authorization (`USER` and `ADMIN`)
- Redis-backed logout revocation
- Redis-cached credential lookups
- Per-IP rate limiting for login and registration
- Password reset tokens with a 15-minute TTL
- TOTP-based MFA with setup, enable, disable, and challenge verification
- Docker Compose setup for the API, PostgreSQL, and Redis

## Technology

| Component | Technology |
| --- | --- |
| Language | Java 21 |
| Framework | Spring Boot 3.5.16 |
| Security | Spring Security OAuth2 Resource Server |
| Authentication | HS256 JWT |
| Password hashing | BCrypt |
| Database | PostgreSQL 17 |
| Cache | Redis 7 |
| Build | Maven |

## Architecture

```mermaid
flowchart TD
    Client["Client"]

    subgraph API["Spring Boot API"]
        Filter["Per-IP rate limiting filter<br/>Login and registration"]
        Security["Spring Security filter chain<br/>HS256 JWT resource server"]
        Auth["AuthController"]
        Profile["ProfileController"]
        Admin["AdminController"]
        Lookup["UserAuthenticationLookupService"]
        Reset["PasswordResetService"]
        MFA["TotpService"]
        Revocation["JwtRevocationService"]
        Repository["UserRepository"]
    end

    PostgreSQL[("PostgreSQL 17<br/>Accounts and MFA settings")]
    Redis[("Redis 7<br/>Tokens, challenges, cache and revocation")]

    Client -->|"HTTP request"| Filter
    Filter --> Security
    Security -->|"Public auth routes"| Auth
    Security -->|"Bearer token + USER"| Profile
    Security -->|"Bearer token + ADMIN role"| Admin

    Auth --> Lookup
    Auth --> Repository
    Auth --> Reset
    Auth --> MFA
    Auth --> Revocation
    Lookup -->|"Spring cache: userCredentials"| Redis
    Lookup --> Repository
    Repository -->|"JPA"| PostgreSQL
    Reset -->|"Read and update account"| Repository
    Reset -->|"15-minute reset token"| Redis
    MFA -->|"MFA challenge: 5-minute TTL"| Redis
    Revocation -->|"Revoked JTI until access-token expiry"| Redis
    Auth -->|"Opaque refresh token<br/>7-day TTL"| Redis
    Auth -->|"Signed access token<br/>HS256"| Client
```

### Component responsibilities

| Area | Responsibility |
| --- | --- |
| `AuthController` | Registration, login, access/refresh token issuance, MFA setup and verification, logout, and password reset endpoints |
| `ProfileController` | Returns the identity represented by the authenticated JWT |
| `AdminController` | Confirms role-protected administrative access |
| `SecurityConfig` | Configures stateless Spring Security, JWT signing/validation, role conversion, public routes, and protected routes |
| `RateLimitingFilter` | Applies fixed-window limits to login and registration requests by client IP |
| `UserAuthenticationLookupService` | Loads users and caches credential lookups for BCrypt and role/MFA checks |
| `PasswordResetService` | Creates and consumes reset tokens and updates BCrypt password hashes |
| `TotpService` | Generates TOTP secrets and verifies six-digit authenticator codes |
| `JwtRevocationService` | Stores revoked access-token JTIs in Redis and checks them during JWT validation |
| `UserRepository` | Persists accounts and MFA configuration through Spring Data JPA |

### Authentication flow

```mermaid
stateDiagram-v2
    [*] --> PasswordVerification
    PasswordVerification --> MFAChallenge: MFA enabled
    PasswordVerification --> Authenticated: MFA disabled
    MFAChallenge --> Authenticated: Valid TOTP code
    MFAChallenge --> MFAChallenge: Invalid code
    Authenticated --> Refreshed: Valid refresh token
    Refreshed --> Authenticated: Rotated token pair
    Authenticated --> Revoked: Logout
    Refreshed --> Revoked: Logout
    Revoked --> [*]
```

1. The client sends a request to the Spring Boot API.
2. The rate-limiting filter checks authentication requests by client IP.
3. Spring Security permits public authentication endpoints or validates protected requests with an HS256 JWT.
4. Login loads the account through the credential cache, verifies the BCrypt password hash, and issues an access/refresh token pair when MFA is disabled.
5. With MFA enabled, password verification creates a five-minute Redis-backed MFA challenge. A matching TOTP code exchanges the challenge for an access/refresh token pair.
6. Refresh requests atomically consume and remove an opaque Redis refresh token, then issue a new token pair. The old refresh token cannot be reused.
7. Protected requests validate issuer, signature, expiry, and the revoked-JTI list. The JWT roles claim supplies `USER` or `ADMIN` authorities.
8. Logout revokes the access-token JTI and removes the user's refresh-token family from Redis.

### Redis state

| Redis key or pattern | Purpose | Lifetime |
| --- | --- | --- |
| `userCredentials::<email>` | Cached credential lookup from the Spring cache | Redis cache configuration default |
| `refresh-token:<uuid>` | Opaque refresh token mapped to the account email | 7 days |
| `refresh-tokens:<email>` | Set of active refresh tokens for a user | Refreshed to the refresh-token lifetime |
| `mfa-challenge:<uuid>` | Account email waiting for TOTP verification | 5 minutes |
| `password-reset:<uuid>` | Account email authorized to reset a password | 15 minutes |
| `revoked-jwt:<jti>` | Revoked access-token identifier | Remaining access-token lifetime |

## Quick start

### Prerequisites

- Docker Desktop or Docker Engine with Compose

Create a local environment file:

**Windows PowerShell**

```powershell
Copy-Item .env.example .env
```

**Linux/macOS**

```bash
cp .env.example .env
```

Set `DB_PASSWORD` and `JWT_SECRET` in `.env`. `JWT_SECRET` must be Base64-encoded and must decode to at least 32 bytes.

Generate a secret in PowerShell:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
[Convert]::ToBase64String($bytes)
```

Start the stack:

```bash
docker compose up --build -d
docker compose logs -f app
```

The API is available at `http://localhost:8080`.

| Service | Host address |
| --- | --- |
| API | `http://localhost:8080` |
| PostgreSQL | `localhost:5433`, database `authdb`, user `authuser` |
| Redis | `localhost:6379` |

Stop the stack:

```bash
docker compose down
```

Remove the PostgreSQL volume and all accounts:

```bash
docker compose down -v
```

## API

| Method | Endpoint | Access | Description |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Public | Register a `USER` account |
| `POST` | `/api/auth/login` | Public | Return a JWT or an MFA challenge |
| `POST` | `/api/auth/forgot-password` or `/api/auth/forgot` | Public | Create a password reset token |
| `POST` | `/api/auth/reset-password` or `/api/auth/reset` | Public | Reset a password |
| `POST` | `/api/auth/mfa/setup` | Bearer token | Generate a TOTP secret and authenticator URI |
| `POST` | `/api/auth/mfa/enable` | Bearer token | Enable MFA after verifying a TOTP code |
| `POST` | `/api/auth/mfa/disable` | Bearer token | Disable MFA after verifying a TOTP code |
| `POST` | `/api/auth/mfa/verify` | Public | Exchange an MFA challenge for a JWT |
| `POST` | `/api/auth/refresh` | Public | Rotate a refresh token and issue a new token pair |
| `POST` | `/api/auth/logout` | Bearer token | Revoke the current JWT |
| `GET` | `/api/me` | Bearer token | Return the authenticated email |
| `GET` | `/api/admin/status` | Bearer token (`ADMIN`) | Confirm admin access |

### Register

```bash
curl -i -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"TestPass123!"}'
```

Response: `201 Created`

```json
{
  "id": 1,
  "email": "test@example.com",
  "role": "USER"
}
```

The email must be valid and the password must contain 8-72 characters. An existing email returns `409 Conflict`.

### Login

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"TestPass123!"}'
```

Response: `200 OK`

```json
{
  "tokenType": "Bearer",
  "accessToken": "<jwt>",
  "expiresInSeconds": 1800,
  "refreshToken": "<opaque-refresh-token>",
  "refreshExpiresInSeconds": 604800,
  "mfaRequired": false,
  "mfaChallengeToken": null
}
```

### Refresh

```bash
curl -X POST http://localhost:8080/api/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken":"<opaque-refresh-token>"}'
```

Refresh tokens are single-use and rotate on every successful refresh. Invalid or expired
refresh tokens return `401 Unauthorized`.

Invalid credentials return `401 Unauthorized`:

```json
{
  "error": "Invalid credentials"
}
```

When MFA is enabled, password login returns a short-lived challenge instead of an access token:

```json
{
  "tokenType": null,
  "accessToken": null,
  "expiresInSeconds": 0,
  "mfaRequired": true,
  "mfaChallengeToken": "<challenge-token>"
}
```

Verify the six-digit authenticator code within five minutes:

```bash
curl -X POST http://localhost:8080/api/auth/mfa/verify \
  -H "Content-Type: application/json" \
  -d '{"challengeToken":"<challenge-token>","code":"123456"}'
```

### MFA setup

Generate a TOTP secret and authenticator-app URI while authenticated:

```bash
curl -X POST http://localhost:8080/api/auth/mfa/setup \
  -H "Authorization: Bearer <jwt>"
```

Add the returned `secret` or `otpauthUri` to an authenticator app, then enable MFA by submitting a current six-digit code:

```bash
curl -X POST http://localhost:8080/api/auth/mfa/enable \
  -H "Authorization: Bearer <jwt>" \
  -H "Content-Type: application/json" \
  -d '{"code":"123456"}'
```

To disable MFA, submit a current code through `/api/auth/mfa/disable` using the same request format.

### Password reset

Request a reset token:

```bash
curl -X POST http://localhost:8080/api/auth/forgot-password \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com"}'
```

The response is intentionally the same for known and unknown emails. It includes `resetToken` when the account exists:

```json
{
  "message": "If the email is registered, a password reset token has been issued.",
  "resetToken": "<reset-token>"
}
```

This project returns reset tokens directly for local/demo use. A production deployment should deliver them through a secure email service.

Reset the password:

```bash
curl -X POST http://localhost:8080/api/auth/reset-password \
  -H "Content-Type: application/json" \
  -d '{"token":"<reset-token>","newPassword":"NewPass123!"}'
```

`resetToken` is accepted as an alias for `token`, and `password` is accepted as an alias for `newPassword`. Invalid or expired tokens return `400 Bad Request`.

### Profile

```bash
curl http://localhost:8080/api/me \
  -H "Authorization: Bearer <jwt>"
```

### Logout

```bash
curl -i -X POST http://localhost:8080/api/auth/logout \
  -H "Authorization: Bearer <jwt>"
```

Logout returns `204 No Content` and revokes the JWT's JTI in Redis until the token expires. Requests over the configured authentication rate limits return `429 Too Many Requests`.

## Run locally with Maven

### Prerequisites

- Java 21
- Maven
- PostgreSQL
- Redis

Start PostgreSQL and Redis:

```bash
docker compose up -d db redis
```

### Debug in IntelliJ IDEA

Start the local dependencies before launching the application:

```bash
docker compose up -d db redis
```

`src/main/resources/application.yml` activates the `dev` profile by default:

```yaml
spring:
  application:
    name: springboot-jwt-postgres
  profiles:
    active: ${SPRING_PROFILES_ACTIVE:dev}
```

Relevant connection and JWT settings in `src/main/resources/application-dev.yaml`:

```yaml
server:
  port: 8080

spring:
  datasource:
    url: ${DB_URL:jdbc:postgresql://localhost:5433/authdb}
    username: ${DB_USERNAME:authuser}
    password: ${DB_PASSWORD:local_dev_password}
    driver-class-name: org.postgresql.Driver
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}

app:
  jwt:
    secret: ${JWT_SECRET}
    issuer: springboot-jwt-postgres
    expiry-minutes: 60
    refresh-expiry-days: 7
  rate-limit:
    enabled: true
    login-limit: 5
    login-window-seconds: 60
    register-limit: 3
    register-window-seconds: 60
```

In IntelliJ IDEA, open **Run → Edit Configurations → JwtAuthApplication** and add these environment variables:

```text
DB_URL=jdbc:postgresql://localhost:5433/authdb
DB_USERNAME=authuser
DB_PASSWORD=<your-database-password>
JWT_SECRET=<your-jwt-secret>
REDIS_HOST=localhost
SPRING_PROFILES_ACTIVE=dev
```

`JWT_SECRET` must be Base64-encoded and decode to at least 32 bytes. Run `JwtAuthApplication` in Debug mode after setting the variables.
Keep the actual `DB_PASSWORD` and `JWT_SECRET` in your local run configuration, not in this README. `REDIS_HOST` is a hostname, so use `localhost` (not a Redis JDBC/connection URL).

Set environment variables and run the application.

**Windows PowerShell**

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5433/authdb"
$env:DB_USERNAME = "authuser"
$env:DB_PASSWORD = "<database-password>"
$env:JWT_SECRET = "<base64-secret>"
$env:REDIS_HOST = "localhost"
$env:REDIS_PORT = "6379"

mvn spring-boot:run
```

**Linux/macOS**

```bash
export DB_URL="jdbc:postgresql://localhost:5433/authdb"
export DB_USERNAME="authuser"
export DB_PASSWORD="<database-password>"
export JWT_SECRET="<base64-secret>"
export REDIS_HOST="localhost"
export REDIS_PORT="6379"

mvn spring-boot:run
```

Run tests:

```bash
mvn test
```

## Configuration

| Variable/property | Default | Description |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/authdb` | PostgreSQL JDBC URL |
| `DB_USERNAME` | `authuser` | PostgreSQL username |
| `DB_PASSWORD` | `local_dev_password` | PostgreSQL password |
| `JWT_SECRET` | Required | Base64-encoded secret that decodes to at least 32 bytes |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `RATE_LIMIT_ENABLED` | `true` | Enable authentication endpoint rate limiting |
| `RATE_LIMIT_LOGIN_LIMIT` | `5` | Login requests allowed per IP per window |
| `RATE_LIMIT_LOGIN_WINDOW_SECONDS` | `60` | Login rate-limit window |
| `RATE_LIMIT_REGISTER_LIMIT` | `10` | Registration requests allowed per IP per window |
| `RATE_LIMIT_REGISTER_WINDOW_SECONDS` | `60` | Registration rate-limit window |
| `app.jwt.issuer` | `jwt-auth-demo` | JWT issuer |
| `app.jwt.expiry-minutes` | `30` | Access-token lifetime |
| `JWT_REFRESH_EXPIRY_DAYS` | `7` | Refresh-token lifetime |
| `app.jwt.refresh-expiry-days` | `7` | Refresh-token lifetime |

## Project structure

```text
src/main/java/com/example/jwtauth/
├── auth/
├── password/
├── security/
├── user/
└── JwtAuthApplication.java
```

## CI/CD

GitHub Actions runs `mvn verify` on pushes and pull requests. JaCoCo generates HTML and XML coverage reports under `target/site/jacoco/`, and CI uploads them as the `jacoco-coverage-report` artifact for 14 days. After verification, pushes to `master` and version tags matching `v*` build and publish the Docker image to GitHub Container Registry (`ghcr.io/<owner>/springboot-jwt-postgres`). The `master` image is also tagged `latest`; version tags are preserved.

## Troubleshooting

### API container does not start

Check environment and resolved Compose values:

```bash
docker compose config
docker compose logs app
```

Confirm that `JWT_SECRET` is valid Base64 and decodes to at least 32 bytes.

### Database or Redis connection fails

```bash
docker compose up -d db redis
docker compose ps
```

When running the app locally, PostgreSQL is available on host port `5433`; the app container connects to PostgreSQL through the internal `db:5432` address.

### JWT is rejected

Use `Authorization: Bearer <accessToken>` and confirm the token has not expired or been revoked. The JWT issuer must match `jwt-auth-demo`.

## Security notes

- All normal application endpoints are stateless.
- Revoked JWT JTIs are stored in Redis until the original token expiry.
- Credential lookups and BCrypt hashes are cached in Redis through Spring's cache abstraction.
- Password reset tokens are randomly generated and expire after 15 minutes.
- MFA challenges expire after five minutes and are consumed after successful TOTP verification.
- TOTP verification accepts the current 30-second code and one adjacent time window.
- Account deletion or password changes do not immediately revoke an existing JWT.
- Refresh tokens are opaque, stored in Redis, single-use, and rotated on refresh.
- Logging out revokes the access token JTI and all refresh tokens for the authenticated user.
- `spring.jpa.hibernate.ddl-auto=update` is intended for development. Use migrations before production.
- Use HTTPS and a secrets manager outside a trusted local environment.

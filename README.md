# Spring Boot JWT Authentication

@author chethan chirag reddy

A stateless JWT authentication API built with Java 21 and Spring Boot 3.5. PostgreSQL stores user accounts, Redis caches authentication lookups and stores expiring password reset tokens, and Spring Security validates HS256 bearer tokens.

## Features

- Email/password registration and login
- BCrypt password hashing
- Stateless HS256 JWT access tokens
- Redis-backed logout and token revocation
- Protected `/api/me` profile endpoint
- Redis-backed credential lookup caching
- Configurable per-IP rate limits for login and registration
- Password reset tokens in Redis expire after 15 minutes
- Docker Compose setup for the API, PostgreSQL, and Redis

## Stack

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

```text
Client
  |
  | HTTP + optional Bearer JWT
  v
Spring Security -> RateLimit filter -> Auth / Profile controllers
                         |                  |
                         |                  +-> PostgreSQL (users)
                         |
                         +-> Redis (credential cache, revoked JTIs, reset tokens)
```

JWTs contain an issuer, subject, issued-at time, expiry, and unique JTI. PostgreSQL owns user accounts, Redis caches successful credential lookups for 10 minutes, stores revoked JTIs until token expiry, and stores password reset tokens for 15 minutes.

## Quick start with Docker Compose

### Prerequisites

- Docker Desktop or Docker Engine with Compose

### 1. Configure environment variables

Copy the example environment file:

**Windows PowerShell**

```powershell
Copy-Item .env.example .env
```

**Linux/macOS**

```bash
cp .env.example .env
```

Set `DB_PASSWORD` and `JWT_SECRET` in `.env`. `JWT_SECRET` must be a Base64-encoded value that decodes to at least 32 bytes.

Generate a suitable secret in PowerShell:

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
[Convert]::ToBase64String($bytes)
```

Example `.env` format:

```dotenv
DB_PASSWORD=replace_with_a_strong_password
JWT_SECRET=<base64-encoded-32-byte-secret>
```

### 2. Start the services

```bash
docker compose up --build -d
docker compose logs -f app
```

The API is available at `http://localhost:8080`.

| Service | Host port |
| --- | --- |
| API | `8080` |
| PostgreSQL | `5433` |
| Redis | `6379` |

PostgreSQL is reachable at `jdbc:postgresql://localhost:5433/authdb` with username `authuser`.

### 3. Stop the services

```bash
docker compose down
```

To remove the PostgreSQL volume and all registered accounts:

```bash
docker compose down -v
```

## API

| Method | Endpoint | Authentication | Description |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Public | Create an account |
| `POST` | `/api/auth/login` | Public | Authenticate and return a JWT |
| `POST` | `/api/auth/forgot-password` | Public | Issue a 15-minute password reset token |
| `POST` | `/api/auth/reset-password` | Public | Reset a password using a valid reset token |
| `POST` | `/api/auth/logout` | Bearer token | Revoke the current JWT |
| `GET` | `/api/me` | Bearer token | Return the authenticated email |

### Register

```bash
curl -i -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"TestPass123!"}'
```

Successful registration returns `201 Created`:

```json
{
  "id": 1,
  "email": "test@example.com"
}
```

The email must be valid and the password must be between 8 and 72 characters. An existing email returns `409 Conflict`.

### Login

```bash
curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"TestPass123!"}'
```

Successful login returns `200 OK`:

```json
{
  "tokenType": "Bearer",
  "accessToken": "<jwt>",
  "expiresInSeconds": 1800
}
```

Invalid credentials return `401 Unauthorized` with:

```json
{
  "error": "Invalid credentials"
}
```

### Password reset

Request a reset token:

```bash
curl -i -X POST http://localhost:8080/api/auth/forgot-password \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com"}'
```

The response includes a 15-minute `resetToken` for this demo. In production, deliver this value through a secure email service instead of returning it in the API response.

Reset the password with:

```bash
curl -i -X POST http://localhost:8080/api/auth/reset-password \
  -H "Content-Type: application/json" \
  -d '{"token":"<resetToken>","newPassword":"NewPass123!"}'
```

Invalid or expired reset tokens return `400 Bad Request`. A successful reset invalidates the token and clears the cached credential lookup for the account. The alias fields `resetToken` and `password` are also accepted in the reset request.

### Get the current profile

```bash
curl http://localhost:8080/api/me \
  -H "Authorization: Bearer <jwt>"
```

Response:

```json
{
  "email": "test@example.com"
}
```

### Logout

```bash
curl -i -X POST http://localhost:8080/api/auth/logout \
  -H "Authorization: Bearer <jwt>"
```

Logout returns `204 No Content` and immediately revokes the JWT. Revoked tokens receive `401 Unauthorized` until their original expiry time.

Requests that exceed the configured rate limit return `429 Too Many Requests`. The response includes `Retry-After`, `X-RateLimit-Limit`, `X-RateLimit-Remaining`, and `X-RateLimit-Reset` headers.

## Run locally with Maven

### Prerequisites

- Java 21
- Maven
- PostgreSQL
- Redis

Start PostgreSQL and Redis from Docker while running the application locally:

```bash
docker compose up -d db redis
```

Set the application environment and run it.

**Windows PowerShell**

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5433/authdb"
$env:DB_USERNAME = "authuser"
$env:DB_PASSWORD = "<your-database-password>"
$env:JWT_SECRET = "<your-base64-secret>"
$env:REDIS_HOST = "localhost"
$env:REDIS_PORT = "6379"

mvn spring-boot:run
```

**Linux/macOS**

```bash
export DB_URL="jdbc:postgresql://localhost:5433/authdb"
export DB_USERNAME="authuser"
export DB_PASSWORD="<your-database-password>"
export JWT_SECRET="<your-base64-secret>"
export REDIS_HOST="localhost"
export REDIS_PORT="6379"

mvn spring-boot:run
```

Run the test suite:

```bash
mvn test
```

The unit tests cover credential lookup/caching behavior and fixed-window authentication endpoint rate limiting.

## Configuration

| Variable or property | Default | Description |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/authdb` | PostgreSQL JDBC URL |
| `DB_USERNAME` | `authuser` | PostgreSQL username |
| `DB_PASSWORD` | `local_dev_password` | PostgreSQL password |
| `JWT_SECRET` | Required | Base64-encoded secret of at least 32 bytes |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `RATE_LIMIT_ENABLED` | `true` | Enable authentication endpoint rate limiting |
| `RATE_LIMIT_LOGIN_LIMIT` | `5` | Login requests allowed per IP per window |
| `RATE_LIMIT_LOGIN_WINDOW_SECONDS` | `60` | Login rate-limit window |
| `RATE_LIMIT_REGISTER_LIMIT` | `10` | Registration requests allowed per IP per window |
| `RATE_LIMIT_REGISTER_WINDOW_SECONDS` | `60` | Registration rate-limit window |
| `app.jwt.issuer` | `jwt-auth-demo` | JWT issuer claim |
| `app.jwt.expiry-minutes` | `30` | JWT lifetime in minutes |

## Project structure

```text
src/main/java/com/example/jwtauth/
├── auth/
│   ├── ApiExceptionHandler.java
│   ├── AuthController.java
│   └── ProfileController.java
├── password/
│   └── PasswordResetService.java
├── security/
│   ├── JwtRevocationService.java
│   ├── RateLimitProperties.java
│   ├── RateLimitingFilter.java
│   ├── RevokedJwtValidator.java
│   └── SecurityConfig.java
├── user/
│   ├── AppUser.java
│   ├── UserRepository.java
│   └── UserAuthenticationLookupService.java
└── JwtAuthApplication.java
```

## Troubleshooting

### App container fails at startup

Check that `.env` contains a valid `JWT_SECRET` and `DB_PASSWORD`:

```bash
docker compose config
docker compose logs app
```

`JWT_SECRET` must be Base64-encoded and decode to at least 32 bytes. A bad secret or database password mismatch prevents startup or database connectivity.

### PostgreSQL or Redis connection errors

For local Maven runs, make sure the containers are running:

```bash
docker compose up -d db redis
docker compose ps
```

The Compose database is exposed on host port `5433`. The application container uses internal port `5432` through the `db` service.

### JWT is rejected

Confirm that the request uses `Authorization: Bearer <accessToken>`, the token has not expired, and the issuer matches `jwt-auth-demo`. Tokens are also rejected after logout until their original expiry time.

## Security notes

- JWTs are signed with HS256 and validated for issuer and expiry.
- Tokens are stateless and are not stored in PostgreSQL; revoked JTIs are stored in Redis until token expiry.
- Redis caches successful email lookups and BCrypt password hashes for 10 minutes; plaintext passwords are never cached.
- Password reset tokens are randomly generated, stored in Redis with a 15-minute TTL, and consumed after use.
- Forgot-password responses do not reveal whether an account exists. Configure a real email delivery provider before production use.
- Account deletion or password changes do not immediately revoke an already-issued JWT.
- Logout revokes the current access token through its JTI; the implementation does not provide refresh tokens, roles, or MFA.
- `spring.jpa.hibernate.ddl-auto=update` is intended for development. Use a migration tool such as Flyway or Liquibase in production.
- Use HTTPS and a secrets manager before deploying outside a local or trusted environment.

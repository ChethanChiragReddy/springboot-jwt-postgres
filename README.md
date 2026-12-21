# Spring Boot JWT Authentication

A stateless JWT authentication API built with Java 21 and Spring Boot 3.5. It uses PostgreSQL for account data, Redis for login lookup caching, and Spring Security with signed HS256 tokens.

## Features

- Email/password registration
- BCrypt password hashing
- JWT login with a configurable 30-minute lifetime
- Protected `/api/me` profile endpoint
- Redis caching for authentication lookups
- Per-IP rate limiting for login and registration
- Docker Compose stack with PostgreSQL, Redis, and the application
- Duplicate-email and invalid-credentials handling

## Technology

| Component | Technology |
| --- | --- |
| Runtime | Java 21 |
| Framework | Spring Boot 3.5.16 |
| Security | Spring Security and OAuth2 resource server |
| Authentication | HS256 JWT |
| Passwords | BCrypt |
| Database | PostgreSQL 17 |
| Cache | Redis 7 |
| Build | Maven |
| Deployment | Docker and Docker Compose |

## API

| Method | Path | Authentication | Description |
| --- | --- | --- | --- |
| `POST` | `/api/auth/register` | Public | Create an account |
| `POST` | `/api/auth/login` | Public | Validate credentials and return a JWT |
| `GET` | `/api/me` | Bearer token | Return the authenticated email |

### Register

```http
POST /api/auth/register
Content-Type: application/json

{
  "email": "test@example.com",
  "password": "TestPass123!"
}
```

Returns `201 Created` with the user ID and email. An existing email returns `409 Conflict`.

### Login

```http
POST /api/auth/login
Content-Type: application/json

{
  "email": "test@example.com",
  "password": "TestPass123!"
}
```

Successful login returns:

```json
{
  "tokenType": "Bearer",
  "accessToken": "<jwt>",
  "expiresInSeconds": 1800
}
```

Invalid credentials return `401 Unauthorized`.

### Get the current profile

```http
GET /api/me
Authorization: Bearer <jwt>
```

Response:

```json
{
  "email": "test@example.com"
}
```

## Run with Docker Compose

### Prerequisites

- Docker Desktop
- PowerShell or a POSIX-compatible shell

### 1. Create the environment file

Windows PowerShell:

```powershell
Copy-Item .env.example .env
```

Linux/macOS:

```bash
cp .env.example .env
```

Set a strong database password and JWT secret in `.env`.

Generate a JWT secret with PowerShell:

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
[Convert]::ToBase64String($bytes)
```

The secret must decode to at least 32 bytes. The JWT secret and database password are:

```dotenv
DB_PASSWORD=replace_with_a_strong_password
JWT_SECRET=<base64-encoded-32-byte-secret>
```

### 2. Start the stack

```bash
docker compose up --build -d
docker compose logs -f app
```

The API is available at `http://localhost:8080`.

Docker Compose exposes:

- Application: `localhost:8080`
- PostgreSQL: `localhost:5433`
- Redis: `127.0.0.1:6379`

### 3. Try the API

PowerShell:

```powershell
$body = @{
  email = "test@example.com"
  password = "TestPass123!"
} | ConvertTo-Json

$registered = Invoke-RestMethod `
  -Method Post `
  -Uri "http://localhost:8080/api/auth/register" `
  -ContentType "application/json" `
  -Body $body

$login = Invoke-RestMethod `
  -Method Post `
  -Uri "http://localhost:8080/api/auth/login" `
  -ContentType "application/json" `
  -Body $body

Invoke-RestMethod `
  -Uri "http://localhost:8080/api/me" `
  -Headers @{ Authorization = "Bearer $($login.accessToken)" }
```

curl:

```bash
curl -i -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"TestPass123!"}'

curl -i -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"TestPass123!"}'
```

Use the `accessToken` returned by login as the Bearer token in subsequent requests.

### 4. Stop the stack

```bash
docker compose down
```

To delete the PostgreSQL volume and all registered users:

```bash
docker compose down -v
```

## Run locally with Maven

### Prerequisites

- Java 21
- Maven
- PostgreSQL
- Redis

You can start PostgreSQL and Redis with Docker while running the application locally:

```bash
docker compose up -d db redis
```

Set the required environment variables and start the application. On Windows PowerShell:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5433/authdb"
$env:DB_USERNAME = "authuser"
$env:DB_PASSWORD = "<your-database-password>"
$env:JWT_SECRET = "<your-base64-secret>"
$env:REDIS_HOST = "localhost"
$env:REDIS_PORT = "6379"

mvn spring-boot:run
```

On Linux/macOS:

```bash
export DB_URL="jdbc:postgresql://localhost:5433/authdb"
export DB_USERNAME="authuser"
export DB_PASSWORD="<your-database-password>"
export JWT_SECRET="<your-base64-secret>"
export REDIS_HOST="localhost"
export REDIS_PORT="6379"

mvn spring-boot:run
```

Run the test suite with:

```bash
mvn test
```

## Configuration

| Variable | Default | Description |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/authdb` | PostgreSQL JDBC URL |
| `DB_USERNAME` | `authuser` | PostgreSQL username |
| `DB_PASSWORD` | `local_dev_password` | PostgreSQL password |
| `JWT_SECRET` | Required | Base64-encoded secret of at least 32 bytes |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `RATE_LIMIT_ENABLED` | `true` | Enable public authentication endpoint rate limiting |
| `RATE_LIMIT_LOGIN_LIMIT` | `5` | Login requests allowed per IP per login window |
| `RATE_LIMIT_LOGIN_WINDOW_SECONDS` | `60` | Login rate-limit window in seconds |
| `RATE_LIMIT_REGISTER_LIMIT` | `10` | Registration requests allowed per IP per registration window |
| `RATE_LIMIT_REGISTER_WINDOW_SECONDS` | `60` | Registration rate-limit window in seconds |
| `app.jwt.issuer` | `jwt-auth-demo` | JWT issuer claim |
| `app.jwt.expiry-minutes` | `30` | JWT lifetime |

## Project structure

```text
src/main/java/com/example/jwtauth/
├── auth/
│   ├── AuthController.java
│   ├── ProfileController.java
│   └── ApiExceptionHandler.java
├── security/
│   └── SecurityConfig.java
├── user/
│   ├── AppUser.java
│   ├── UserRepository.java
│   └── UserAuthenticationLookupService.java
└── JwtAuthApplication.java
```

## Security and limitations

- JWTs are signed with HS256 and validated for issuer and expiry.
- Tokens are stateless and are not stored in PostgreSQL.
- Redis caches an email and BCrypt password hash for 10 minutes. It does not cache plaintext passwords.
- Login and registration requests are limited per client IP. Limited requests return `429 Too Many Requests` with `Retry-After` and rate-limit headers.
- Account deletion or password changes do not immediately revoke an already-issued JWT.
- This project does not include logout/revocation, refresh tokens, email verification, password reset, roles, rate limiting, or MFA.
- `spring.jpa.hibernate.ddl-auto=update` is for development. Use database migrations such as Flyway or Liquibase in production.
- Use HTTPS and a secrets manager before deploying outside a local or trusted environment.

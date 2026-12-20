# ClaimFlow

A claims management system for a health-insurance third-party administrator (TPA). It replaces a desk that works from email and Excel with one system that checks cover, moves each cashless claim through fixed stages, holds approved amounts against the family's sum insured, and calculates the final bill line by line by rule.

Built by Chamath Pesara as an individual project in the LogicVeda Technologies internship programme (Java Full Stack, group 04), for a **simulated client**: a TPA in Hyderabad described in a business requirements document. It uses fake data only.

**Live demo:** `<paste the Render address here>` (the first load can take about a minute while the free server wakes up)

## Test accounts (demo data, fake)

Every account uses the password `Dev#12345`. These exist only in the demo and local `dev` profile.

| User | Role | What to try |
| --- | --- | --- |
| `desk1` | Desk executive | Search members, register a request, move stages, enter the final bill, attach documents |
| `mo1` | Medical officer | Approve amounts up to Rs. 2,00,000, raise queries, final approval |
| `smo1` | Senior medical officer | Deny with a reason, approve above Rs. 2,00,000, reopen a closed claim |
| `admin1` | Administrator | Admin tab: member file load, non-payable items, room-rent rules, required documents, network hospitals |
| `viewerA` | Insurer viewer | Read-only, sees only Insurer A's claims |
| `otherdesk` | Desk executive of another company | Sees none of the first company's records (404) |

Fake members to search for: `DEV-A1` (covered), `DEV-A-OLD` (cover ended in June, so a December admission is refused), `DEV-B1` (Insurer B).

## What it does

- **Members and cover:** loads a 32,000-row member file in the background with a row-by-row report (loaded, loaded with a stated correction, left out with a reason). Loading the same file again changes nothing. A claim is refused if the member was not covered on the admission date.
- **Claims:** claim numbers per branch and financial year with no gaps, even when several people register at once. Fixed stages enforced on the server; only a senior medical officer can deny; every step is stored with person and time.
- **Approvals:** an approved amount is held against the family's sum insured at once, so two approvals at the same moment cannot exceed it. Enhancements, a Rs. 2,00,000 senior limit, and a first-response clock that leaves out query time.
- **Final bill:** non-payable items, room-rent limit with proportion, co-pay and the balance cap, calculated on the server with every deduction explained. The room-rent rule is chosen by insurer and admission date. A bill entered under another rule can be previewed and recalculated as a new version.
- **Documents:** PDF, JPEG and PNG up to 15 MB, type checked from the file content, with a required-document list per claim type that blocks closing a claim.
- **Printed documents:** the cashless authorisation letter and the final bill processing sheet as PDF, with amounts in words.
- **Isolation:** several companies in one installation; another company's or another insurer's records answer "not found".

## Tech stack

Java 21, Spring Boot 3 (Spring Security, JDBC), PostgreSQL with Flyway migrations, React 18 with TypeScript (Vite), OpenPDF, JUnit 5 with Testcontainers, Docker and Docker Compose, GitHub Actions, Render.
Redis and RabbitMQ are started by Docker Compose as the brief requires; Release 1.0 does not use them yet (the member load runs as a Spring background job).

## Architecture

```
Browser (React, TypeScript)  --/api-->  Spring Boot REST API  --JDBC-->  PostgreSQL
                                          |  services: claims, stages, approvals, bills, documents, PDFs, member load
                                          +  Flyway migrations in backend/src/main/resources/db/migration
```
Amounts are whole paise on the server; the browser only displays them. Every business table carries `company_id`.

## Run it locally

You need Java 21, Maven 3.9, Node 20 and Docker Desktop.

```bash
# 1. PostgreSQL, Redis, RabbitMQ
docker compose up -d

# 2. Backend (port 18080; PowerShell needs the quotes)
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"

# 3. Frontend, in a second terminal
cd frontend
npm install
npm run dev          # http://localhost:5173, /api is proxied to the backend
```

The `dev` profile adds the fake users and members above. Never use it with real data.

On Windows, port 5432 or 8080 can be reserved by the system. If Docker or the backend says a port is not available, run `net stop winnat`, start again, then `net start winnat` (administrator PowerShell), or choose a port outside the ranges shown by `netsh interface ipv4 show excludedportrange protocol=tcp`.

## Tests

```bash
cd backend && mvn test          # unit tests and integration tests against a real PostgreSQL (Docker must be running)
cd frontend && npm run build    # type check and build
```

The tests cover cover-on-admission-date, 20 parallel registrations giving consecutive numbers, two simultaneous approvals not exceeding the sum insured, every stage rule and role rule, company and insurer isolation, the bill calculation against hand-worked figures, documents, reopening and corrections. GitHub Actions runs them on every push (`.github/workflows/ci.yml`).

## Deployment

One Docker image serves the API and the React build from a single address (`Dockerfile`). `render.yaml` describes the Render service and its PostgreSQL database; set `DB_URL` to the database's internal JDBC address in the Render dashboard. The demo uses the `dev` profile with fake data only.

## Repository layout

```
backend/    Spring Boot application, Flyway migrations, tests
frontend/   React + TypeScript screens
docs/       Design notes and the decisions and assumptions made while building
Dockerfile, docker-compose.yml, render.yaml, .github/workflows/ci.yml
```

## Data and privacy

No client file, member data or load report is in this repository (`*.csv` is ignored). Only invented demo data is used. Names and phone numbers are never written to logs.

## Known limits

Sign-in keeps credentials in memory (a refresh signs you out): production would use a token login. Documents are stored in the database. Reimbursement claims, hospital payments and enrolment are outside this release. Assumptions waiting for client confirmation are listed in `docs/`.

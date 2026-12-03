<p align="center">
  <a href="https://github.com/kunj-sampat/InvoiceMate">
    <img src="assets/logo.svg" alt="InvoiceMate Logo" width="92" height="92">
  </a>
</p>

<h1 align="center">InvoiceMate</h1>

<p align="center">
  <strong>Full-Stack GST Invoicing, Inventory Intelligence &amp; AI Financial Operations Platform</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Spring%20Boot-3.4.3-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot 3.4.3">
  <img src="https://img.shields.io/badge/Database-PostgreSQL%20%7C%20H2-336791?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL and H2">
  <img src="https://img.shields.io/badge/Frontend-Vanilla%20ES6%2B-F7DF1E?style=flat-square&logo=javascript&logoColor=black" alt="Vanilla JS ES6+">
  <img src="https://img.shields.io/badge/Docker-Multi--Stage-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker Multi-Stage">
  <img src="https://img.shields.io/badge/Tests-37%20JUnit%205%20Passing-205646?style=flat-square&logo=junit5&logoColor=white" alt="37 Tests Passing">
</p>

<p align="center">
  <a href="#core-features">Features</a> &bull;
  <a href="#system-architecture">Architecture</a> &bull;
  <a href="#engineering-decisions--challenges-solved">Engineering Decisions</a> &bull;
  <a href="#tech-stack">Tech Stack</a> &bull;
  <a href="#quick-start">Quick Start</a> &bull;
  <a href="#api-surface">API Surface</a>
</p>

---

## Why InvoiceMate?

Small businesses, freelancers, and growing retail teams often juggle spreadsheets for GST math, separate tools for stock counts, manual email follow-ups for overdue receivables, and bloated ERP suites built for enterprises.

**InvoiceMate** consolidates the complete revenue-to-inventory lifecycle into a fast, multi-tenant web application built on **Java 21 + Spring Boot 3.4** and a dependency-light **Vanilla JS** workspace — pairing GST tax automation, server-side PDF rendering, UPI payment links, SMTP dunning workflows, and **MateAI** (an integrated financial & inventory copilot).

> **Deployment Ready:** Ships with a multi-stage `Dockerfile`, container healthcheck (`/api/public/health`), `render.yaml` Blueprint, and zero-config H2 fallback for instant local evaluation.

---

## Core Features

### 1. GST Invoicing, Estimates & UPI Payment Links
- **Automated GST Engine:** Computes **CGST + SGST** (intra-state) or **IGST** (inter-state) automatically from business/client state codes and HSN/SAC tax rates.
- **Estimates & Retainers:** Draft quotes (`estimates.html`), convert approved quotes to tax invoices in one click (`POST /api/invoices/{id}/convert`), duplicate invoices, and schedule recurring billing cycles (`recurring.html`).
- **4 Print & Server-Rendered PDF Templates:** Generates downloadable PDFs server-side via **OpenPDF 2.0.3** alongside responsive browser print layouts.
- **Public UPI Payment Portal (`pay.html`):** Generates shareable tokenized URLs (`/api/public/invoices/{token}`) displaying itemized invoices, PDF download, and scannable **dynamic UPI QR codes** (`upi://pay?...`).
- **Credit Notes & Partial Payments:** Record multi-tranche payments, view client ledger statements (`customer-statement.html`), and issue GST-compliant credit notes (`POST /api/credit-notes`).

### 2. MateAI — Financial & Inventory Copilot
- **Unified AI Drawer (`Ctrl+.` / `⌘.`):** Sticky slide-over workspace drawer with 24-hour conversation dividers and persistent history.
- **Natural-Language Financial Copilot (`POST /api/ai/copilot`):** Answers business questions using real-time revenue, overdue receivables, profit, and inventory metrics queried from your workspace database.
- **AI Receipt Scanner (`POST /api/ai/scan-receipt`):** Parses unstructured receipt text into categorized expenses (vendor, date, amount, GST) and saves directly to the expense ledger.
- **Payment-Risk Radar (`GET /api/ai/risk-radar`):** Identifies overdue/slow-paying clients, scores collection risk, and drafts context-aware follow-up messages.
- **Restock Priority & Slow-Mover Margin Audit (`POST /api/ai/stock-intelligence`):** Allocates limited restock budgets across low-stock SKUs by priority and flags tied-up capital or thin-margin products.

### 3. Inventory Integrity & Cost-Price Accounting
- **Decoupled Manual Stock Ledger (`StockMovement`):** Creating or editing invoices never silently deletes or corrupts physical inventory counts; stock adjustments are explicit and audit-logged (`/api/products/movements`).
- **Cost Price vs. Selling Price Separation:** Tracks supplier purchase `costPrice` independently from customer `unitPrice` so *Estimated Restock Cost*, inventory valuation, and gross margin metrics reflect true procurement cost.

### 4. Email Delivery & Dunning Automation
- **1-Click PDF Email Dispatch (`POST /api/invoices/{id}/email`):** Emails rendered PDF invoices/estimates over **SMTP (`STARTTLS`)** with account-owner `Reply-To` headers and sender attribution.
- **3-Stage Payment Escalation:** Dispatches contextual reminders (upcoming due date, due today, overdue escalation) and records every dispatch in `InvoiceActivity`.
- **Transactional Auth Mailer:** Sends 6-digit **Email OTP** codes for passwordless sign-in / password reset and a one-time onboarding welcome email.

### 5. Application Security & Power-User Productivity
- **Defense-in-Depth Access Control & Anti-IDOR:** Stateless **JWT (`JJWT 0.12.6`)** + server-side `ROLE_*` RBAC (`/admin/**`, `/api/admin/**`), strict multi-tenant `userId` ownership checks across all CRUD/linked resources, and UUID-only `shareToken` lookup on public invoice portals.
- **Brute-Force & Auth Hardening:** Multi-modal **Password / Google OAuth2 (`aud`-verified) / Email OTP** login protected by sliding-window rate limits (`5/min` auth, `120/min` API), 5-attempt login lockout, 5-minute single-use OTPs, and shared password-strength enforcement (`PasswordPolicy`).
- **XSS, CSP & Upload Magic-Byte Validation:** Enforces `Content-Security-Policy` headers and HTML-escaped UI rendering, isolates MateAI prompts & strips unsafe output links, and validates uploaded logos via actual binary magic bytes (`PNG`/`JPG`/`WEBP`) saved under random UUIDs via [LogoController](backend/src/main/java/com/invoicemate/controller/LogoController.java).
- **Edge & Calculation Integrity:** Blocks `/.env`, `/.git`, `.sql`, and production `/h2-console` exposure, scopes CORS origins, recalculates/clamps server-side totals (`>= 0`) with bounded DTOs, and uses parameterized JPQL queries across all repositories.
- **Productivity & GST Analytics (`reports.html`):** Global Command Palette (`Ctrl+K` / `/`), bulk invoice actions (*Mark Paid*, *Delete*, *CSV*, *PDF ZIP*), aging buckets, quarterly GST reports, and full JSON workspace backup.

---

## System Architecture

```mermaid
flowchart LR
    Client["Browser Client\n(Vanilla ES6+ UI, Ctrl+K Palette, UPI QR, MateAI Drawer)"]

    subgraph Edge["Security & Traffic Guard"]
        RL["RateLimitFilter\n(Auth: 5/min | API: 120/min)"]
        JWT["JwtAuthFilter + SecurityConfig\n(Stateless JJWT 0.12.6 + BCrypt)"]
    end

    subgraph Core["Spring Boot 3.4.3 Backend (Java 21)"]
        Ctrl["17 REST Controllers\n(/api/**, /api/public/** & /uploads/logos/**)"]
        Svc["15 Domain Services\n(Invoicing, OpenPDF, Mail, Reports, Exports, AI)"]
        DNS["FallbackHostsResolverProvider\n(Java 21 SPI DNS Fallback)"]
    end

    subgraph Infra["Persistence & External Services"]
        DB[("PostgreSQL (Neon)\n/ H2 Dev DB")]
        SMTP["SMTP Server\n(STARTTLS Email & OTP)"]
        OAuth["Google OAuth2"]
        LLM["OpenAI-Compatible\nLLM Inference API"]
    end

    Client -->|"HTTPS / REST JSON + Bearer JWT"| RL
    RL --> JWT
    JWT --> Ctrl
    Ctrl --> Svc
    Svc -->|"Spring Data JPA + HikariCP"| DB
    Svc -->|"JavaMail + PDF Attachment"| SMTP
    Svc -->|"ID Token Verification"| OAuth
    Svc -->|"Structured Prompts"| LLM
    DNS -.->|"Host Override Resolution"| DB
```

---

## Engineering Decisions & Challenges Solved

1. **Java 21 DNS SPI for Resilient Cloud DB Connectivity (`FallbackHostsResolverProvider`)**
   - *Challenge:* Cloud PostgreSQL endpoints (e.g., Neon pooler hostnames) can intermittently fail resolution on restrictive local/ISP DNS resolvers while SMTP and OAuth require live DNS.
   - *Solution:* Implemented a custom `java.net.spi.InetAddressResolverProvider` (`META-INF/services/java.net.spi.InetAddressResolverProvider`) that resolves explicit entries from an optional `hosts.txt` map while delegating all other hostnames (`smtp.gmail.com`, OAuth, AI endpoints) transparently to the OS resolver.

2. **Zero-Dependency Sliding-Window Rate Limiter (`RateLimitFilter`)**
   - *Solution:* Built an IP-bucketed `OncePerRequestFilter` backed by a bounded `ConcurrentHashMap` (`MAX_TRACKED_BUCKETS = 5,000`, 60-second window) enforcing **5 req/min** on `/api/auth/**` (mitigating brute-force & OTP flooding) and **120 req/min** on `/api/**`, emitting standard HTTP `429`, `Retry-After`, and `X-RateLimit-Limit` headers without requiring an external Redis cluster.

3. **Quota-Safe AI Grounding Without Silent Hallucinations (`GrokAiService` & `AiController`)**
   - *Challenge:* LLM rate limits can break UX or worse, tempt fallback logic into returning fabricated financial advice.
   - *Solution:* Grounded AI prompts with server-computed workspace aggregates and consolidated Restock Priority + Slow-Mover Margin Audits into single structured JSON requests. When upstream quota limits trigger, the service locks AI endpoints cleanly with a deterministic reset countdown rather than synthesizing unverified financial numbers.

4. **Strict Multi-Tenant Ownership & Reverse-Proxy Readiness**
   - *Solution:* Every invoice, customer, product, payment, expense, credit note, and stock movement query is scoped server-side to the authenticated `User` ID, while public payment portal links (`pay.html`) rely on opaque unguessable `shareToken` values. Configured `server.forward-headers-strategy=framework` so OAuth redirects and shareable URLs resolve `https://` cleanly behind Render/reverse proxies.

5. **Memory-Conscious Packaging, O(1) Batch Hydration & Database Pool Tuning**
   - *Solution:* Multi-stage Docker build (`maven:3.9.9-eclipse-temurin-21` -> `eclipse-temurin:21-jre-jammy`) bundles both API and static frontend assets into a lightweight container capped at `-Xmx384m`, paired with HikariCP pool bounds (`maximum-pool-size=10` on Postgres profile, `min-idle=5`), Hibernate JDBC batching (`hibernate.jdbc.batch_size=50`), Gzip response compression, and `O(1)` batch query hydration across reporting and backup exports (verified via Hibernate `Statistics`: 50 invoices + 100 items + 50 payments load in 4, 2, and 8 SQL statements respectively).

---

## Tech Stack

| Layer | Technology | Purpose |
| :--- | :--- | :--- |
| **Language & Runtime** | Java 21 (LTS) | Backend services, records/modern collections, `InetAddressResolverProvider` SPI |
| **Backend Framework** | Spring Boot 3.4.3 (`Web`, `Security`, `Data JPA`, `Validation`, `Mail`) | Layered REST API, stateless security filters, ORM, SMTP dispatch |
| **Authentication** | JJWT `0.12.6`, BCrypt, Google OAuth2, Email OTP | Multi-modal identity & stateless token verification |
| **PDF & Export** | OpenPDF `2.0.3`, Java `ZipOutputStream`, CSV | Server-side PDF invoices, public receipts, bulk ZIP & backup exports |
| **Database** | PostgreSQL (Production / Neon), H2 (Local Dev), MySQL Driver | Relational ledger with HikariCP pooling & Hibernate JDBC batching |
| **Frontend** | HTML5, CSS3, Vanilla ES6+ JavaScript | Multi-page app (`23` views), custom charts, QR generator, print CSS |
| **AI Layer** | OpenAI-compatible HTTP Chat Completions + Server Grounding | Financial copilot, receipt extraction, payment-risk radar, stock intelligence |
| **Container & Cloud** | Multi-stage `Dockerfile`, `render.yaml` | Reproducible cloud container with `/api/public/health` probe |
| **Testing** | JUnit 5, Spring Boot Test, Mockito | Service, security filter, AI lock behavior, Hibernate query-count, and DNS resolver coverage |

---

## Automated Tests

All **37 unit, service, and Web Security tests** across **12 test classes** pass (`mvn test` — `0` failures, `0` skipped):

| Test Suite | Tests | Verified Scope |
| :--- | :---: | :--- |
| `SecurityServicesTest` | 6 | Public token IDOR block, cross-tenant check, PNG/JPG magic-byte upload & UUID naming, login lockout, AI URL guardrails, Google OAuth token verification |
| `SecurityWebMvcTest` | 6 | Edge blocking (`/.env`, `/.git`, `.sql`), `Content-Security-Policy` headers, RBAC on `/admin`, legacy `users.role` migration, DB logo persistence across disk resets, `POST /api/payments`, appearance persistence & scheduled recurring billing |
| `AiFeaturesTest` | 5 | Live copilot context, stock intelligence JSON audit, strict quota lock & reset timing |
| `AuthOtpAndWelcomeTest` | 4 | OTP expiry/verification, password reset flow, onboarding welcome email trigger |
| `InvoiceServiceTest` | 4 | GST CGST/SGST vs. IGST math, partial payments, manual-only stock preservation |
| `FallbackHostsResolverTest` | 2 | Custom `hosts.txt` DNS lookup overrides & OS resolver pass-through |
| `RateLimitFilterTest` | 2 | Auth (`5/min`) & API (`120/min`) `429` enforcement and headers |
| `BulkAndSearchTest` | 2 | Global command-palette search & bulk invoice operations |
| `CreditNoteServiceTest` | 2 | Credit note creation, balance adjustments, ownership checks |
| `EmailServiceTest` | 2 | SMTP PDF invoice attachment & overdue reminder escalation |
| `QueryOptimizationTest` | 1 | Hibernate `Statistics` benchmark proving `O(1)` batch SQL query count (`4`, `2`, `8` queries across 50 invoices / 100 items / 50 payments) |
| `ReportServiceTest` | 1 | Aging buckets, GST & financial report aggregations |

Run the test suite locally:

```bash
cd backend
mvn test
```

---

## API Surface

<details>
<summary><strong>Explore all 17 REST controller groups (click to expand)</strong></summary>

| Prefix | Responsibilities |
| :--- | :--- |
| `/api/auth` | OTP-verified registration (`/register/otp`, `/register`), login, Google/LinkedIn OAuth exchange, Email OTP (`/otp/request`, `/otp/verify`), forgot-password reset |
| `/api/invoices` | CRUD, pagination (`/paged`), duplicate, estimate convert, PDF (`/pdf`), email dispatch (`/email`), bulk actions (`/bulk/mark-paid`, `/bulk/delete`, `/bulk/pdf-zip`, `/bulk/csv`), activity logs |
| `/api/public/health` | Unauthenticated container & cloud liveness health probe (`HealthController`) |
| `/api/public/invoices` | Tokenized client payment portal (`/{token}`, `/{token}/pdf`) via opaque `shareToken` (`PublicInvoiceController`) |
| `/uploads/logos` | Secure UUID-named logo delivery (`PNG`/`JPG`/`WEBP`) with `nosniff` & restricted CSP (`LogoController`) |
| `/api/products` | Catalog CRUD, bulk import, `costPrice` & manual `PATCH /{id}/stock`, audit ledger (`/movements`) |
| `/api/customers` | Client directory, GSTIN validation, statement & ledger history |
| `/api/payments` | Full & partial payment recording against invoices |
| `/api/expenses` | Business expense ledger, categories, receipt-derived expenses, profit summary |
| `/api/credit-notes` | GST credit notes linked to invoices |
| `/api/recurring` | Recurring retainer schedules & invoice generation |
| `/api/ai` | Copilot (`/copilot`), stock intelligence (`/stock-intelligence`), payment-risk radar (`/risk-radar`, `/payment-risk`), receipt scanner (`/scan-receipt`), T&C generator, status |
| `/api/reports` | Revenue KPIs, aging buckets (`/aging`), top customers, monthly/quarterly GST reports |
| `/api/export` | Invoices CSV, customers CSV, full workspace JSON backup |
| `/api/search` | Global `Ctrl+K` fuzzy search across entities |
| `/api/dashboard` | Summary metrics, cashflow series, recent activity |
| `/api/settings` | Business profile, GSTIN, UPI ID, invoice numbering & template preferences |

</details>

---

## Quick Start

### Prerequisites
- **Option A (Docker):** Docker Desktop / Engine
- **Option B (Local Dev):** Java **21+**, Maven **3.9+**, and a PostgreSQL connection in `.env` (e.g. Neon; H2 is test-scoped for `mvn test`)

### Configure Environment
Copy the template and fill in only the integrations you want active:

```bash
cp .env.example .env
```

<details>
<summary><strong>Environment Variables Reference (from <code>.env.example</code>)</strong></summary>

| Variable | Description | Default / Example |
| :--- | :--- | :--- |
| `PORT` | HTTP server port | `8080` |
| `SPRING_PROFILES_ACTIVE` | Active database profile (`postgres`) | `postgres` |
| `APP_BASE_URL` | Public URL used in emailed payment links & OAuth | `http://localhost:8080` |
| `JWT_SECRET` | HMAC signing key (>= 32 characters) | *required* |
| `SPRING_DATASOURCE_URL` | PostgreSQL JDBC URL (when `postgres` profile active) | `jdbc:postgresql://.../invoicemate?sslmode=require` |
| `SPRING_DATASOURCE_USERNAME` | Database username | — |
| `SPRING_DATASOURCE_PASSWORD` | Database password | — |
| `MAIL_HOST` / `MAIL_PORT` | SMTP host & port (`STARTTLS`) | `smtp.gmail.com` / `587` |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | SMTP login / App Password (for OTP, PDF mail & reminders) | — |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | Google OAuth2 credentials *(optional)* | — |
| `GROK_API_KEY` / `GROK_MODEL` | LLM API key & model identifier *(optional, enables MateAI)* | — |

</details>

### Option A — Run with Docker (Production Parity)

```bash
docker build -t invoicemate:latest .
docker run --rm -p 8080:8080 --env-file .env invoicemate:latest
```

### Option B — Run Locally with Maven (PostgreSQL / Neon via `.env`)

```bash
cd backend
mvn spring-boot:run
```

Then open **`http://localhost:8080`**.

### Option C — One-Click Deploy on Render
This repository includes [`render.yaml`](render.yaml) configured as a Docker Web Service with `/api/public/health` monitoring:
1. Push your repository to GitHub.
2. In Render Dashboard: **New -> Blueprint** and select this repository.
3. Add secret environment variables (`JWT_SECRET`, PostgreSQL `SPRING_DATASOURCE_*`, `MAIL_*`, `GROK_API_KEY`, `APP_BASE_URL`).

---

## Project Structure

```text
InvoiceMate/
├── assets/                          # Brand SVG logo & app icons
├── backend/
│   ├── pom.xml                      # Spring Boot 3.4.3, Java 21, JJWT, OpenPDF, DB drivers
│   └── src/
│       ├── main/java/com/invoicemate/
│       │   ├── config/              # SecurityConfig, JwtAuthFilter, RateLimitFilter, FallbackHostsResolverProvider, WebConfig
│       │   ├── controller/          # 17 REST controllers (/api/**, /api/public/** & /uploads/logos/**)
│       │   ├── dto/                 # Request/response records & validation DTOs
│       │   ├── exception/           # Centralized REST exception handling
│       │   ├── model/               # JPA entities (Invoice, Product, StockMovement, Customer, Payment, CreditNote, EmailOtp, ...)
│       │   ├── repository/          # Spring Data JPA repositories
│       │   └── service/             # 15 domain services (Invoicing, PDF, SMTP Mail, Reports, AI, ...)
│       ├── main/resources/
│       │   ├── application.properties
│       │   ├── application-postgres.properties
│       │   └── META-INF/services/   # Java 21 InetAddressResolverProvider registration
│       └── test/java/com/invoicemate/
│           ├── config/              # DNS resolver & rate-limiter tests
│           ├── security/            # 12 MockMvc Web Security, IDOR, migration, Google OAuth & DB logo fallback tests
│           └── service/             # 21 domain service & Hibernate query-count benchmark tests (AI, Auth OTP, Invoicing, Credit Notes, Email, Search, Reports)
├── database/                        # SQL reference schema & DB documentation
├── frontend/                        # 23 HTML pages, modular css/ & ES6+ js/ modules (served directly by Spring Boot)
├── .env.example                     # Safe documented environment template
├── Dockerfile                       # Multi-stage Maven build -> Eclipse Temurin 21 JRE image (-Xmx384m)
└── render.yaml                      # Render Docker Web Service Blueprint
```

---

## Roadmap

- [x] **Multi-Tenant GST Invoicing & 4 PDF Templates** (CGST/SGST, IGST, Estimates, Credit Notes, Recurring)
- [x] **Public Client Portal & Dynamic UPI QR Payments**
- [x] **Managed Cloud PostgreSQL Integration** (`postgres` profile, HikariCP & JDBC batching)
- [x] **Google OAuth2 & Email OTP / Forgot-Password Flows**
- [x] **MateAI Financial Copilot, Receipt OCR, Risk Radar & Restock Margin Audit**
- [x] **Automated SMTP PDF Dispatch & 3-Stage Escalation Reminders**
- [x] **Global Command Palette (`Ctrl+K`) & Bulk PDF ZIP / CSV Actions**
- [x] **Docker Containerization & Render Blueprint**
- [ ] **IRN / e-Invoice JSON & E-Way Bill Generation**
- [ ] **Scheduled Recurring Auto-Email Cron & Accounting Tally XML Export**

---

## Author

**Kunj Sampat** — Full Stack Developer (India)

<p>
  <a href="https://github.com/kunj-sampat">
    <img src="https://img.shields.io/badge/GitHub-kunj--sampat-0f172a?style=flat-square&logo=github&logoColor=white" alt="GitHub">
  </a>
  <a href="https://www.linkedin.com/in/kunjsampat">
    <img src="https://img.shields.io/badge/LinkedIn-kunjsampat-0077b5?style=flat-square&logo=linkedin&logoColor=white" alt="LinkedIn">
  </a>
</p>

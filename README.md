<div align="center">

<a href="https://github.com/kunj-sampat/InvoiceMate">
  <img src="assets/logo.svg" alt="InvoiceMate Logo" width="88" height="88" />
</a>

<h1>InvoiceMate</h1>

<p>
  <strong>End-to-end GST billing, MateAI intelligence, SMTP automation &amp; UPI settlement.</strong>
</p>

<p>
  <img src="https://img.shields.io/badge/Java-21%20LTS-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 21 LTS" />
  <img src="https://img.shields.io/badge/Spring%20Boot-3.4.3-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot 3.4.3" />
  <img src="https://img.shields.io/badge/Frontend-HTML5%20%7C%20CSS3%20%7C%20Vanilla%20ES6%2B-F7DF1E?style=flat-square&logo=javascript&logoColor=black" alt="Vanilla ES6+ JavaScript" />
  <img src="https://img.shields.io/badge/PostgreSQL-Neon%20%2B%20H2%20Dev-336791?style=flat-square&logo=postgresql&logoColor=white" alt="PostgreSQL Neon and H2" />
  <img src="https://img.shields.io/badge/OpenPDF-2.0.3-D92B2B?style=flat-square&logo=adobeacrobatreader&logoColor=white" alt="OpenPDF 2.0.3" />
  <img src="https://img.shields.io/badge/Tesseract.js-v5%20OCR-4B32C3?style=flat-square" alt="Tesseract.js v5 OCR" />
  <img src="https://img.shields.io/badge/Docker-Multi--Stage-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker" />
  <img src="https://img.shields.io/badge/Tests-47%20JUnit%205%20Passing-205646?style=flat-square&logo=junit5&logoColor=white" alt="47 JUnit 5 Tests Passing" />
</p>

<p>
  <a href="https://invoicemate-v8y4.onrender.com"><strong>Live Demo</strong></a> &bull;
  <a href="#product-walkthrough"><strong>Product Walkthrough</strong></a> &bull;
  <a href="#core-workflows--features">Features</a> &bull;
  <a href="#tech-stack--system-architecture">Architecture</a> &bull;
  <a href="#getting-started">Getting Started</a> &bull;
  <a href="#security--testing-highlights">Security &amp; Tests</a> &bull;
  <a href="#api-surface">API Reference</a>
</p>

<p>
  <a href="#product-walkthrough">
    <img src="https://img.shields.io/badge/%E2%96%B6%20Watch%20Product%20Showcase-4K%2060FPS%20Tour-0f172a?style=for-the-badge" alt="Watch Product Showcase" />
  </a>
  &nbsp;
  <a href="https://invoicemate-v8y4.onrender.com">
    <img src="https://img.shields.io/badge/%E2%9C%A6%20Try%20Live%20App-Render%20Deployment-205646?style=for-the-badge" alt="Try Live InvoiceMate App" />
  </a>
</p>

</div>

---

## Product Walkthrough

<div align="center">
  <a href="demo-video/InvoiceMate_Product_Showcase_4K.mp4">
    <img src="assets/demo-preview.gif" alt="InvoiceMate 4K Product Showcase Preview" width="100%" />
  </a>
  <p>
    <sub>
      <strong>78-Second SaaS Product Launch Film</strong> — Multi-Currency ECB FX, 4 Live Invoice Templates, Dark-Mode Scan-to-Pay UPI Portal, MateAI Copilot, OCR Receipt Scanning, Stock AI &amp; Branded Excel Exports.
      <br/>
      Full master video (<code>3840&times;2160</code> &bull; <code>60 FPS</code> &bull; Synced Audio): <a href="demo-video/InvoiceMate_Product_Showcase_4K.mp4"><code>demo-video/InvoiceMate_Product_Showcase_4K.mp4</code></a> <em>(gitignored via <code>*.mp4</code> for repository size limits)</em>
    </sub>
  </p>
</div>

---

## Executive Overview

Indian freelancers, digital agencies, exporters, and SMB merchants routinely fragment daily operations across disconnected tools—manual spreadsheets for **CGST / SGST / IGST** math, static Word templates for estimates, separate inventory sheets, ad-hoc WhatsApp nudges for overdue bills, and manual bank reconciliation at quarter-end.

**InvoiceMate** unifies this entire financial lifecycle inside a single multi-tenant, production-hardened web platform built with **Java 21 + Spring Boot 3.4.3** and a lightweight, zero-bundler **HTML5 / CSS3 / Vanilla ES6+** interface:

- **Quote-to-Cash Engine:** Generate itemized estimates, convert approved proposals into numbered tax invoices in one click, manage partial payments and GST credit notes, and run automated recurring retainers.
- **Global Export Ready:** Bill in INR (`₹`) or 8 international currencies (`USD`, `EUR`, `GBP`, `SGD`, `AUD`, `CAD`, `JPY`, `CHF`) with live **Frankfurter / ECB** exchange-rate locking and INR-equivalent ledger & GST normalization.
- **Template-Faithful Server PDFs & Frictionless Collection:** Render 4 matching A4 vector PDF templates (`Modern`, `Business`, `Minimal`, `Classic`) using **OpenPDF 2.0.3** with embedded company logos, authorized signatures, and **ZXing** offline **NPCI UPI QR codes** (`upi://pay?...&cu=INR`) alongside a tokenized public payment portal (`pay.html`).
- **MateAI Financial Operations & Browser OCR:** Query live books via natural language, inspect client payment-risk scores, scan expense receipts directly in-browser with **Tesseract.js v5 OCR** into GST Input Tax Credit (ITC) entries, and allocate limited restock budgets using margin intelligence.

---

## Core Workflows & Features

### 01. Security & Multi-Mode Authentication

- **Multi-Modal Identity:** Supports standard email/password authentication, **Google OAuth 2.0** (`aud`-verified ID tokens via Google Identity Services), LinkedIn OAuth, and passwordless **6-digit Email OTP** sign-in.
- **2-Step Verified Registration & Lifecycle Mail:** Enforces 6-digit OTP email verification before account provisioning (`/api/auth/register/otp` &rarr; `/api/auth/register`), OTP-gated password resets, shared password strength validation (`PasswordPolicy`), and automated onboarding welcome emails.
- **Defense-in-Depth Hardening:**
  - Stateless **JJWT 0.12.6** HMAC authentication + BCrypt password hashing + `ROLE_*` method/route authorization.
  - IP sliding-window rate limiting (`RateLimitFilter`: **5 req/min** on `/api/auth/**`, **120 req/min** on `/api/**`) with HTTP `429`, `Retry-After`, and `X-RateLimit-Limit` headers, plus per-account login lockout (`5` failed attempts).
  - Strict `Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, edge blocking (`/.env`, `/.git`, `.sql`, `.yaml`, `Dockerfile`, production `/h2-console`), binary magic-byte validation (`PNG`/`JPG`/`WEBP`) for logo/signature uploads, and multi-tenant `userId` IDOR ownership checks across every entity.

---

### 02. MateAI Intelligence & Automation

- **MateAI Conversational Financial Copilot (`POST /api/ai/copilot`):** Persistent workspace drawer (`Ctrl+J` / `Cmd+J`) and deep integration with the global Command Palette (`Ctrl+K` / `Cmd+K` / `/`) for natural-language queries across receivables, net profit, low-stock SKUs, and overdue invoices—grounded strictly on server-queried database aggregates.
- **AI Client Payment-Risk Watchlist & Audit (`GET /api/ai/risk-radar`, `POST /api/ai/payment-risk`):** Scores customer payment velocity and delinquency exposure, surfaces high-risk accounts, and drafts tailored escalation notices.
- **AI Receipt & Bill Scanner (`Tesseract.js v5` + `POST /api/ai/scan-receipt`):** Runs client-side optical character recognition directly in the browser on uploaded bill images (`eng`), extracts unstructured text, structures vendor/date/taxable amount/GST Input Tax Credit (**ITC**) eligibility via AI, and persists entries directly into the expense ledger.
- **AI Restock & Margin Audit (`POST /api/ai/stock-intelligence`):** Evaluates supplier `costPrice` vs. selling price margins across the catalog, identifies slow-moving inventory tying up capital, and builds a budget-capped procurement priority plan.
- **Resilient Quota Guardrails:** Detects upstream LLM rate-limit exhaustion and enforces deterministic lock timers (`AiRateLimitException`) with countdown visibility in the UI instead of fabricating financial numbers.

---

### 03. Billing, Quotations & Dispatch

- **Live GST & Multi-Currency Invoice Builder:** Real-time calculation of subtotal, percentage discounts, intra-state **CGST + SGST** or inter-state **IGST** by HSN/SAC code, advance payments, and balance due.
- **4 Design-Matched Templates (`HTML` & `OpenPDF 2.0.3`):** Identical rendering between live preview, print CSS, emailed PDF attachments, and bulk ZIP exports across:
  - *Modern* (Royal Blue Tech) &bull; *Business* (Corporate Slate &amp; Lime) &bull; *Minimal* (Swiss Studio Clean) &bull; *Classic* (Warm Heritage Ledger Serif)
- **Brand Assets (`Logo` & `Authorized Signature`):** Upload company logos and authorized signatory images stored under UUID filenames with **PostgreSQL Base64 backup**, automatically rendering logos and signed *"For [Business Name]"* blocks across all 4 PDFs and previews.
- **Multi-Currency Export Billing & Live ECB FX Locking:** Select from `INR`, `USD`, `EUR`, `GBP`, `SGD`, `AUD`, `CAD`, `JPY`, or `CHF`, fetch live or historical reference rates via **Frankfurter (ECB)** (`/api/forex/rate`), lock or manually override the exchange rate on each invoice/estimate, and automatically convert foreign payable balances to INR inside **UPI Scan &amp; Pay QR codes**.
- **Estimates, Credit Notes, Bulk Actions & Retainers:**
  - Formal estimates with 1-click **Convert to Invoice** (`POST /api/invoices/{id}/convert`) carrying over items and locked FX metadata.
  - Itemized **Credit Notes** (`POST /api/credit-notes`) supporting balance adjustment and optional inventory restocking.
  - Bulk invoice actions: **Mark Paid** (multi-invoice transaction), **Delete**, **CSV Export**, and streaming **PDF ZIP Export** (`ZipOutputStream`).
  - Scheduled **Recurring Invoices** (`MONTHLY`, etc.) for predictable retainer/MRR automation.
- **Dispatch & Collection Channels:**
  - 1-click branded **SMTP (`STARTTLS`) email delivery** with server-rendered PDF attachments and owner `Reply-To` headers.
  - **3-Stage Smart Payment Reminders** (upcoming due date, due today escalation, overdue alert) logged in `InvoiceActivity`.
  - **1-Click WhatsApp Sharing**, **Offline NPCI UPI Scan &amp; Pay QR**, and a **Tokenized Public Client Portal** (`pay.html?token=...`) requiring no client login.

---

### 04. Inventory, Accounting & Compliance

- **Catalog, Shelf Barcodes & Low-Stock Radar:** Pure client-side **Code 128 (Subset B)** SVG barcode generation + batch printable labels (`barcode.js`), camera/scanner-gun barcode lookup inside invoice creation (`BarcodeDetector` Web API + keyboard scanner modal), explicit procurement/audit ledger (`StockMovement`) decoupled from draft/invoice edits, and low-stock threshold alerts.
- **Cash-Basis Profit & Receivables Tracking:** Separate expense categories, business cost vs. selling price accounting, interactive canvas P&amp;L and cash-flow charts (`chart.js`), itemized customer account statements (`customer-statement.html`), and **Accounts Receivable Aging** breakdown across **Current**, **1–30**, **31–60**, **61–90**, and **90+ days** (`GET /api/reports/aging`).
- **CA-Ready GST & Zero-Lock-In Exports:** Monthly, quarterly (`Q1–Q4`), and full-FY GSTR-1/3B tax summaries by slab (`0%`, `5%`, `12%`, `18%`, `28%`) + CA CSV export (`reports.html`), paired with full relational JSON workspace backups (`GET /api/export/backup/json`) and entity CSV exports (`GET /api/export/invoices/csv`, `GET /api/export/customers/csv`).

---

## Tech Stack & System Architecture

### Technology Matrix

| Layer | Technologies & Libraries Verified in Codebase | Role & Highlights |
| :--- | :--- | :--- |
| **Backend Runtime** | **Java 21 (LTS)**, **Spring Boot 3.4.3** (`Web`, `Security`, `Data JPA`, `Validation`, `Mail`) | 18 REST controllers, 16 transactional services, custom `InetAddressResolverProvider` SPI (`FallbackHostsResolverProvider`) |
| **Frontend UI** | **HTML5**, **CSS3**, **Vanilla ES6+ JavaScript** (`23` pages, `10` CSS, `27` JS modules) | Multi-page SPA-like dashboard, `Ctrl+K` Command Palette, `Ctrl+J` MateAI Drawer, `<canvas>` charts (`chart.js`) |
| **Database & Pooling** | **PostgreSQL (Neon / Supabase / RDS)**, **H2** (local/test), **HikariCP**, **MySQL Connector/J** | Profile-switched `postgres` dialect, HikariCP pool bounds (`max=10` prod / `15` default), Hibernate JDBC batching (`batch_size=50`) |
| **PDF, QR & Barcodes** | **OpenPDF 2.0.3**, **ZXing Core 3.5.3**, `qrcode-generator@1.4.4`, pure JS **Code-128** SVG (`barcode.js`), `html2pdf.bundle.min.js` | Template-faithful A4 server PDFs, offline vector/SVG UPI QRs, zip streaming (`ZipOutputStream`), thermal/sheet barcode labels |
| **OCR & AI Copilot** | **Tesseract.js v5** (Browser OCR CDN), **Groq / OpenAI-compatible & Gemini HTTP Client** (`GrokAiService`) | Client-side image-to-text OCR + server-grounded AI prompts (`openai/gpt-oss-120b` default configurable) & quota lockouts |
| **Forex & Export Billing** | **Frankfurter / ECB REST API** (`ForexService`, `CurrencyUtil`) | Live & historical FX quotes to INR with 30-minute in-memory cache and per-invoice locked rate snapshots |
| **Mail & OAuth2** | **Spring Boot Starter Mail** (`STARTTLS`), **Google Identity Services**, **LinkedIn OAuth2** | Async OTP auth, welcome onboarding, PDF invoice dispatch, 3-stage dunning reminders |
| **Security** | **JJWT 0.12.6**, **BCrypt**, **Spring Security 6**, custom `RateLimitFilter` | Stateless JWT, sliding-window rate limits, CSP headers, magic-byte file checks, multi-tenant IDOR prevention |
| **Testing** | **JUnit 5**, **Spring Boot Test (`MockMvc`)**, **Mockito**, embedded H2 | **47 passing tests across 15 suites** covering security, IDOR, OTP, FX locking, PDF generation, AI, and Hibernate SQL count |
| **Deployment** | **Docker** (Multi-stage `maven:3.9.9` &rarr; `eclipse-temurin:21-jre-jammy`), **Render (`render.yaml`)** | Containerized `-Xmx384m` runtime with `fonts-dejavu-core` (Unicode `₹`/`€`/`£` PDF glyphs) & `/api/public/health` check |

### System Architecture

```mermaid
flowchart LR
    Browser["Browser Client (HTML5 / CSS3 / Vanilla ES6+)"]
    OCR["Tesseract.js v5 (Client OCR)"]
    Portal["Public Payment Portal (pay.html)"]

    subgraph Edge["Security & Edge Filter Chain"]
        RL["RateLimitFilter (Auth: 5/min | API: 120/min)"]
        Sec["SecurityConfig & JwtAuthFilter (JJWT 0.12.6 + CSP + RBAC)"]
    end

    subgraph Backend["Spring Boot 3.4.3 Backend (Java 21)"]
        Ctrl["18 REST Controllers (/api/**, /api/public/**, /uploads/**)"]
        CoreSvc["Domain Services (Invoicing, Forex, Reports, Payments, CreditNotes)"]
        DocSvc["PdfService (OpenPDF 2.0.3 + ZXing 3.5.3) & EmailService"]
        AiSvc["GrokAiService (Grounded Financial Copilot & Lockouts)"]
        DNS["FallbackHostsResolverProvider (Java 21 DNS SPI)"]
    end

    subgraph Infra["Persistence & External Providers"]
        DB[("PostgreSQL Neon / H2 Dev (HikariCP + Batch 50)")]
        SMTP["SMTP Server (STARTTLS OTP & PDF Mail)"]
        FX["Frankfurter ECB API (Live & Historical FX)"]
        OAuth["Google OAuth2 & LinkedIn OAuth2"]
        LLM["Groq / OpenAI / Gemini API"]
    end

    Browser -->|"HTTPS REST + Bearer JWT"| RL
    Portal -->|"Opaque shareToken"| RL
    Browser -.->|"Receipt Image"| OCR
    OCR -->|"Extracted Text -> /api/ai/scan-receipt"| RL

    RL --> Sec --> Ctrl
    Ctrl --> CoreSvc
    Ctrl --> DocSvc
    Ctrl --> AiSvc

    CoreSvc -->|"Spring Data JPA"| DB
    DNS -.->|"Host Fallback"| DB
    CoreSvc -->|"Live FX Lookup"| FX
    CoreSvc -->|"ID Token Verify"| OAuth
    DocSvc -->|"JavaMail + PDF"| SMTP
    AiSvc -->|"Structured JSON Prompts"| LLM
```

---

## Project Structure

```text
InvoiceMate/
├── assets/                                  # Brand SVG icon, high-res logos & demo-preview.gif showcase
├── backend/
│   ├── pom.xml                              # Maven config (Java 21, Spring Boot 3.4.3, JJWT 0.12.6, OpenPDF 2.0.3, ZXing 3.5.3)
│   └── src/
│       ├── main/java/com/invoicemate/
│       │   ├── config/                      # SecurityConfig, JwtAuthFilter, RateLimitFilter, CurrencyUtil, PasswordPolicy, WebConfig, FallbackHostsResolverProvider
│       │   ├── controller/                  # 18 REST controllers (/api/auth, /api/invoices, /api/forex, /api/ai, /api/public/**, /uploads/**, ...)
│       │   ├── dto/                         # Validated request payloads & projection/analytics DTOs
│       │   ├── exception/                   # Centralized REST error handler (BadRequest, Unauthorized, NotFound, GlobalExceptionHandler)
│       │   ├── model/                       # JPA entities (Invoice, InvoiceItem, Customer, Product, StockMovement, Payment, CreditNote, RecurringInvoice, Expense, EmailOtp, User)
│       │   ├── repository/                  # Spring Data JPA repositories with JPQL queries & indexed lookups
│       │   └── service/                     # 16 domain services (Invoice, Forex, Pdf, Email, Dashboard, Report, Customer, Product, Payment, CreditNote, Recurring, Expense, Export, Auth, User, GrokAi)
│       ├── main/resources/
│       │   ├── application.properties       # Default config, HikariCP tuning, Hibernate JDBC batch=50, SMTP & AI env bindings
│       │   ├── application-postgres.properties # PostgreSQL/Neon production dialect, SSL/pool config, H2 console lockdown
│       │   ├── application-prod.properties  # Production runtime profile settings
│       │   └── META-INF/services/           # Registers Java 21 InetAddressResolverProvider SPI
│       └── test/java/com/invoicemate/
│           ├── config/                      # Rate-limiter & DNS SPI fallback unit tests
│           ├── controller/                  # Full Spring Boot + H2 MockMvc multi-currency E2E integration test
│           ├── security/                    # Auth, IDOR, magic-byte uploads, CSP, RBAC, and DB asset persistence tests
│           └── service/                     # Domain service tests, PDF/FX verification, AI quota locks, and Hibernate query-count benchmark
├── database/
│   └── schema.sql                           # Reference DDL documentation (Hibernate ddl-auto manages live migrations)
├── frontend/
│   ├── *.html                               # 23 dedicated views (dashboard, create-invoice, create-estimate, invoices, estimates, invoice-detail, pay, customers, customer-statement, products, stocks, payments, expenses, recurring, reports, ai-tools, settings, login, register, oauth-callback, terms, privacy, index)
│   ├── css/                                 # 10 stylesheets (design tokens, template styles, print media sheets, responsive layouts)
│   └── js/                                  # 27 ES6+ modules (api.js, layout.js Cmd+K/AI drawer, upi-qr.js, barcode.js, chart.js, page controllers)
├── .env.example                             # Documented environment template
├── .gitignore                               # Ignores secrets (.env), build outputs, DB files & demo video artifacts
├── Dockerfile                               # Multi-stage Maven -> Temurin 21 JRE build with DejaVu Unicode fonts & /api/public/health probe
└── render.yaml                              # Render.com Docker Web Service Blueprint
```

---

## Getting Started

### Prerequisites

- **Docker Setup:** Docker Desktop or Docker Engine.
- **Local Setup:** **Java 21 (JDK)**, **Maven 3.9+**, and a **PostgreSQL** connection in `.env` (Neon / Supabase / local Postgres; H2 is test-scoped for `mvn test`).

> **Zero-Setup Testing vs. Local Runtime:** In [`backend/pom.xml`](backend/pom.xml), `com.h2database:h2` is configured on `<scope>test</scope>` while PostgreSQL and MySQL JDBC drivers are runtime-scoped. Running `mvn test` works immediately with zero external setup, whereas `mvn spring-boot:run` expects PostgreSQL credentials in `.env`.

### Environment Variables Reference (`.env.example` &amp; `application.properties`)

Copy `.env.example` to `.env` before running:

```bash
cp .env.example .env
```

| Variable | Purpose | Default / Example | Required |
| :--- | :--- | :--- | :---: |
| `PORT` | HTTP server port | `8080` | No |
| `SPRING_PROFILES_ACTIVE` | Activates PostgreSQL production dialect &amp; tight Hikari pool | `postgres` | Recommended |
| `APP_BASE_URL` | Canonical origin used in email CTA links &amp; OAuth callbacks | `http://localhost:8080` | Yes (Prod) |
| `JWT_SECRET` | HMAC-SHA signing secret (`>= 32` characters recommended) | *(dev fallback only locally)* | **Yes (Prod)** |
| `SPRING_DATASOURCE_URL` | JDBC URL (`jdbc:postgresql://.../invoicemate?sslmode=require`) | `jdbc:postgresql://localhost:5432/invoicemate` | Yes (`postgres`) |
| `SPRING_DATASOURCE_USERNAME` | PostgreSQL database user | `postgres` / `neondb_owner` | Yes (`postgres`) |
| `SPRING_DATASOURCE_PASSWORD` | PostgreSQL database password | — | Yes (`postgres`) |
| `MAIL_HOST` / `MAIL_PORT` | SMTP relay host and port (`STARTTLS`) | `smtp.gmail.com` / `587` | For Emails |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | SMTP username &amp; App Password (OTP, invoices, reminders) | — | For Emails |
| `MAIL_FROM` | Sender display/from address fallback | `MAIL_USERNAME` | For Emails |
| `MAIL_ENABLED` | Toggle outbound SMTP dispatch (`true` / `false`) | `true` | No |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | Google Identity OAuth2 credentials | — | Optional |
| `LINKEDIN_CLIENT_ID` / `LINKEDIN_CLIENT_SECRET` | LinkedIn OAuth2 code exchange credentials *(in `application.properties`)* | — | Optional |
| `GROK_API_KEY` / `GROK_MODEL` | API key &amp; model for MateAI (`Groq` OpenAI-compatible or `Gemini`/`OpenAI`) | `openai/gpt-oss-120b` | Optional |

### Option A — Run Locally with Maven

```bash
# 1. Configure your Postgres & mail credentials
cp .env.example .env

# 2. Launch Spring Boot (serves both /api/** and frontend/ static pages on port 8080)
cd backend
mvn spring-boot:run
```

Access the workspace at **`http://localhost:8080`**.

### Option B — Run with Docker (Production Parity)

```bash
# 1. Build multi-stage image (compiles backend JAR + bundles frontend/ + DejaVu Unicode fonts)
docker build -t invoicemate:latest .

# 2. Start container using your .env configuration
docker run --rm -p 8080:8080 --env-file .env invoicemate:latest
```

The container automatically monitors liveness via `HEALTHCHECK` against `GET /api/public/health` (`-Xmx384m` heap cap). A one-click Blueprint for **Render** is also defined in [`render.yaml`](render.yaml).

### Running the Test Suite

```bash
cd backend
mvn test
```

No external PostgreSQL, SMTP, LLM, or Frankfurter network dependency is needed to execute `mvn test`—external API calls are isolated via local embedded mock servers and H2 in-memory databases.

---

## Security & Testing Highlights

### Security Architecture Summary

| Control Domain | Implementation Details Verified in Code |
| :--- | :--- |
| **Access Control & Anti-IDOR** | Stateless `JwtAuthFilter`, `ROLE_*` enforcement on `/admin/**` &amp; `/api/admin/**`, server-side `userId` verification across every CRUD &amp; child-item endpoint, and unguessable UUID `shareToken` isolation on `/api/public/invoices/**`. |
| **Traffic & Auth Protection** | `RateLimitFilter` enforces `5/min` on `/api/auth/**` &amp; `120/min` on `/api/**` (up to `5,000` IP buckets); 5-attempt login lockout in `AuthService`; 5-minute single-use OTPs; `PasswordPolicy` complexity enforcement. |
| **Browser & Content Hardening** | Strict `Content-Security-Policy` headers (`object-src 'none'`, `frame-ancestors 'self'`, `base-uri 'self'`), HTML-escaped template/chart/UI rendering, and server-side edge blocking on `/.env`, `/.git`, `.sql`, `.properties`, `.yaml`, `/hosts.txt`, `Dockerfile`, and production `/h2-console`. |
| **Upload & Calculation Integrity** | Uploaded company logos and authorized signatures are inspected via binary magic bytes (`PNG`/`JPG`/`WEBP`), written under sanitized UUID paths, backed up as Base64 in DB for ephemeral disk resilience, and delivered via [LogoController](backend/src/main/java/com/invoicemate/controller/LogoController.java) with `nosniff`. Tax, GST, FX, and balance math is recalculated server-side. |

### Verified Automated Test Suite (**47 Passing Tests across 15 Suites**)

Latest verified `mvn test` run: **Tests run: 47, Failures: 0, Errors: 0, Skipped: 0**.

| Test Suite | Tests | Scope Verified |
| :--- | :---: | :--- |
| `SecurityServicesTest` | 7 | Public `shareToken` anti-IDOR, cross-tenant ownership rejection, PNG/JPG magic-byte upload checks, failed-login lockout, AI URL guardrails, Google ID token verification, per-user UPI settings isolation |
| `SecurityWebMvcTest` | 6 | Sensitive file edge blocking (`/.env`, `/.git`, `.sql`), `Content-Security-Policy` verification, admin RBAC, legacy role migration, DB logo fallback across disk resets, payments &amp; recurring billing |
| `AiFeaturesTest` | 5 | Copilot workspace grounding, Restock &amp; Margin JSON audit, deterministic quota lockout behavior |
| `AuthOtpAndWelcomeTest` | 4 | OTP generation/verification/expiry, forgot-password reset flow, one-time welcome SMTP trigger |
| `InvoiceServiceTest` | 4 | GST CGST/SGST vs. IGST math, partial payments, manual-only inventory integrity, estimate conversion |
| `MultiCurrencyForexTest` | 6 | Frankfurter HTTP 301 redirect &amp; 30-min cache, auto FX lock &amp; estimate carryover, INR dashboard/expense/product/aging/GST conversion, 4-template OpenPDF USD &amp; QR rendering |
| `FallbackHostsResolverTest` | 2 | Custom Java 21 `hosts.txt` DNS SPI overrides and transparent OS resolver fallback |
| `RateLimitFilterTest` | 2 | HTTP `429` enforcement and `Retry-After` / `X-RateLimit-Limit` headers on `/api/auth/**` &amp; `/api/**` |
| `BulkAndSearchTest` | 2 | Global `Ctrl+K` fuzzy command search and bulk invoice operations |
| `CreditNoteServiceTest` | 2 | GST credit note issuance, balance deductions, restock toggles, ownership guards |
| `EmailServiceTest` | 2 | Branded SMTP PDF email attachment and staged payment reminder dispatch |
| `PdfAndSignatureTest` | 2 | Template-faithful A4 OpenPDF export across templates (`modern`, `business`, `minimal`, `classic`), estimate QR suppression, authorized signature box |
| `MultiCurrencyWebMvcTest` | 1 | Full Spring Boot + H2 + `MockMvc` end-to-end test covering `/api/forex/**`, EUR estimate -> invoice conversion, PDF bytes, public portal token JSON, dashboard/aging INR conversion &amp; CSV exports |
| `QueryOptimizationTest` | 1 | Hibernate `Statistics` assertion proving bounded `O(1)` SQL query counts (`4`, `2`, `8` SQL queries across 50 invoices / 100 items / 50 payments) |
| `ReportServiceTest` | 1 | AR aging buckets (`Current`, `0-30`, `31-60`, `61-90`, `90+`), excluding drafts, paid bills &amp; estimates |

---

## API Surface

<details>
<summary><strong>Explore all 18 REST controllers across 17 route prefixes (click to expand)</strong></summary>

| Controller Prefix | Primary Endpoints &amp; Purpose |
| :--- | :--- |
| `/api/auth` | OTP-verified registration (`/register/otp`, `/register`), login (`/login`), Google/LinkedIn OAuth (`/google`, `/linkedin`), passwordless Email OTP (`/otp/request`, `/otp/verify`), forgot-password reset |
| `/api/invoices` | CRUD, pagination (`/paged`), duplicate, estimate conversion (`/{id}/convert`), OpenPDF export (`/{id}/pdf`), SMTP PDF email &amp; reminders (`/{id}/email`), activity log, bulk `/bulk/mark-paid`, `/bulk/delete`, `/bulk/pdf-zip`, `/bulk/csv` |
| `/api/forex` | Supported ISO-4217 export currencies (`/currencies`) and live/historical Frankfurter ECB quote lookup (`/rate`) |
| `/api/public` | Health check probe (`/api/public/health`), auth provider discovery (`/api/public/auth-config`), tokenized client invoice &amp; PDF portal (`/api/public/invoices/{token}`, `/pdf`) |
| `/uploads` | Magic-byte verified asset delivery (`/uploads/logos/{file}`, `/uploads/signatures/{file}`) with DB Base64 resilience &amp; `nosniff` |
| `/api/ai` | Natural-language Copilot (`/copilot`), Receipt AI parsing (`/scan-receipt`), Risk Radar (`/risk-radar`, `/payment-risk`), Stock/Margin Audit (`/stock-intelligence`), Invoice Parser, T&amp;C Generator, Quota Status (`/status`) |
| `/api/products` | Catalog CRUD, bulk import (`/bulk`), `costPrice` &amp; manual `PATCH /{id}/stock`, procurement/audit trail (`/movements`) |
| `/api/customers` | Client directory, GSTIN management, itemized customer statements (`/{id}/statement`) |
| `/api/payments` | Invoice payment history &amp; tranche recording against balances |
| `/api/credit-notes` | Paged credit notes, invoice credit lookup, creation with optional stock restock, voiding |
| `/api/expenses` | Ledger CRUD, OCR receipt logging, categories (`/categories`), cash-basis profit summary (`/profit-summary`) |
| `/api/recurring` | Recurring schedule setup, active/pause toggle (`/{id}/toggle`), on-demand invoice generation (`/{id}/generate`) |
| `/api/reports` | Revenue analytics, top customers (`/top-customers`), AR aging buckets (`/aging`), GSTR-1/3B reports (`/gst-report`, `/gst-quarterly`) |
| `/api/export` | Invoices CSV (`/invoices/csv`), Customers CSV (`/customers/csv`), full JSON workspace backup (`/backup/json`) |
| `/api/search` | Unified command-palette search across invoices, customers &amp; products |
| `/api/dashboard` | Summary KPIs (`/summary`) &amp; revenue chart series (`/revenue`) |
| `/api/settings` | Profile, invoice defaults, template appearance, logo/signature uploads &amp; deletions, password change, account deletion |

</details>

---

## License & Author

### License

Distributed under the **MIT License**. Feel free to study, fork, or adapt the architecture for personal and portfolio use.

### Author

**Kunj Sampat** (`kunj-sampat`) — Full-Stack Java &amp; Web Engineer

<p>
  <a href="https://github.com/kunj-sampat">
    <img src="https://img.shields.io/badge/GitHub-kunj--sampat-0f172a?style=flat-square&logo=github&logoColor=white" alt="GitHub kunj-sampat" />
  </a>
  <a href="https://www.linkedin.com/in/kunjsampat">
    <img src="https://img.shields.io/badge/LinkedIn-kunjsampat-0077b5?style=flat-square&logo=linkedin&logoColor=white" alt="LinkedIn kunjsampat" />
  </a>
</p>

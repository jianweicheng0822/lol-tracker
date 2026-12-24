# LoL Tracker

![Java](https://img.shields.io/badge/Java_21-ED8B00?style=flat&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-6DB33F?style=flat&logo=spring-boot&logoColor=white)
![React](https://img.shields.io/badge/React-61DAFB?style=flat&logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat&logo=typescript&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat&logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-DC382D?style=flat&logo=redis&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=flat&logo=docker&logoColor=white)
![AWS](https://img.shields.io/badge/AWS_EC2-FF9900?style=flat&logo=amazonec2&logoColor=white)
![Playwright](https://img.shields.io/badge/Playwright-2EAD33?style=flat&logo=playwright&logoColor=white)

A full-stack League of Legends stats site: search any player by Riot ID for their rank, match history, champion performance and LP over time, and let an AI agent rule on who threw the game. Built with Spring Boot, React and PostgreSQL, and run in production on AWS with automated testing, security scanning and zero-downtime deploys.

**Live:** [https://loltracker.lol](https://loltracker.lol) &nbsp; ![Unique visitors, counted live by the site's own analytics](https://img.shields.io/endpoint?url=https%3A%2F%2Floltracker.lol%2Fapi%2Fstats%2Fvisitors-badge)

![Demo: searching a Challenger player, their LP progression chart, an expanded match scoreboard, per-champion stats, then the leaderboard](screenshots/demo.gif)

## Engineering highlights

- **Zero-downtime deploys on a single 1 GB server.** Each release starts next to the running one (blue/green) and nginx switches over only once it's healthy; if it never gets healthy, the old version keeps serving. Measured during a deploy: 0 failed requests out of 1,046. → [Deployment](#deployment)
- **1,000+ automated tests gate every deploy.** 604 frontend unit tests, 555 backend unit and 36 integration tests (real PostgreSQL via Testcontainers), and 22 Playwright end-to-end runs on desktop and phone. Smoke tests then check the live site after each release. → [Testing](#testing)
- **Security-reviewed.** OAuth sign-in hardened against login CSRF, per-visitor rate limits behind Cloudflare, Stripe webhook signature checks, and CodeQL scanning with 0 open alerts. → [Security](#security)
- **Accessible.** Checked with axe-core (0 violations on every page); every control works from the keyboard, and the layout holds down to a 320px-wide phone.
- **Fast despite a rate-limited data source.** About 65% of the 14M+ Riot API lookups so far were served from Redis, which takes a 10-match history load from ~700 ms to ~200 ms. A two-window sliding limiter keeps calls under both of Riot's caps (20 requests per second and 100 per 2 minutes), and leaderboards are prefetched in the background within that budget. When the budget runs out or Riot fails, pages show the last copy they got (kept 24 hours) and say how old it is, instead of an error; large responses are gzipped so the 64 MB Redis holds more of them.
- **Its own data pipeline.** A scheduled job records matches and LP for tracked players, building the LP history Riot doesn't provide: 140K+ matches and 35K+ LP snapshots for 1,200+ players so far.
- **Self-built, bot-filtered usage analytics.** Page views and feature use (player lookups, live games, match details, sign-ups) are recorded in PostgreSQL. Bots, the post-deploy smoke tests and the admins' own browsers are left out, and raw IPs are never stored. An admin page shows visitors, referrers and feature use, and a summary of the day before is emailed every morning. Bot traffic that had nearly doubled reported usage (a script polling the API with a browser user agent) was found and removed, along with requests pages make on their own. A visitor now counts only after a real interaction (scroll, click, tap, key), which leaves out scrapers that drive a real browser; an alert email goes out within 15 minutes of an unusual spike and says whether it looks like people or a scraper. → [Real usage](#real-usage)
- **An AI agent that has to show its evidence.** "Who threw?" on a match page sends an agent to investigate your team: it picks what to look up (lane matchups, every death, objectives) through function calls, then announces the verdict out loud, from a police lineup of your team to a stamped case report. The server checks each verdict before anyone sees it: every number must come from a fact the agent was given, and the blame must be plausible. If it fails twice or OpenAI is down, rules decide instead. About $0.04 per match, stored so nobody pays twice. → [How it works](#who-threw)
- **Streaming AI coaching behind a PRO tier (in testing, admins only).** Match analysis streams from OpenAI over Server-Sent Events. PRO is granted only by signature-verified Stripe webhooks (Stripe runs in test mode, so no real charges).

## Real usage

The badge at the top is the live count from the site's own analytics. Since launch on Nov 8, 2026:

- **1,100+ unique visitors in 4 weeks** (reached Dec 5), about 40 a day, over half from organic search (Bing, DuckDuckGo, Brave, Yahoo)
- **Bot traffic removed:** a script polling the API with a browser user agent had nearly doubled reported usage; it's now filtered out, past data included
- **A scraper caught and removed:** on Dec 11 a scraper opened ~3,000 player pages in 45 minutes, each from a different home-internet IP (residential proxies) in a real browser, so it looked like 3,000 new visitors. Cloudflare's logs gave it away: every request used one of two exact browser versions, with no phones and no HTTP/3, unlike real traffic. It's now challenged at Cloudflare and left out of the numbers, past data included
- **38% opened a player profile** and 10% went on to open a full match
- **5% came back** on another day

What that says: people find the site through search, look up one player and leave, so retention, not reach, is the weak spot.

## Screenshots

<table>
  <tr>
    <td align="center"><b>Home (logged in, with favorites)</b><br><img src="screenshots/home.png" alt="Home page, logged in, with a favorite player" width="400" /></td>
    <td align="center"><b>Overview</b><br><img src="screenshots/overview.png" alt="Player overview with rank, LP history and recent matches" width="400" /></td>
  </tr>
  <tr>
    <td align="center"><b>Leaderboard</b><br><img src="screenshots/leaderboard.png" alt="Challenger leaderboard" width="400" /></td>
    <td align="center"><b>Multi-Search</b><br><img src="screenshots/multi-search.png" alt="Multi-Search comparing two players" width="400" /></td>
  </tr>
  <tr>
    <td align="center"><b>Match History</b><br><img src="screenshots/match-history.png" alt="Recent matches with an expanded scoreboard" width="400" /></td>
    <td align="center"><b>Match Page</b><br><img src="screenshots/match-page.png" alt="Shareable page for a single match" width="400" /></td>
  </tr>
  <tr>
    <td align="center"><b>LP Progression</b><br><img src="screenshots/performance.png" alt="Ranked progression chart over 30 days" width="400" /></td>
    <td align="center"><b>Champions</b><br><img src="screenshots/champions.png" alt="Per-champion stats" width="400" /></td>
  </tr>
  <tr>
    <td align="center"><b>Who Threw? The lineup</b><br><img src="screenshots/who-threw-lineup.png" alt="Who threw: the losing team's five champions in a police lineup" width="400" /></td>
    <td align="center"><b>Who Threw? The case report</b><br><img src="screenshots/who-threw-report.png" alt="Who threw: a stamped case report naming the guilty champion, the accomplice and the one released" width="400" /></td>
  </tr>
  <tr>
    <td align="center"><b>Login, PRO &amp; Feedback</b><br><img src="screenshots/modals.png" alt="Login, PRO upgrade and Feedback dialogs side by side" width="400" /></td>
    <td align="center"><b>Mobile</b><br><img src="screenshots/mobile.png" alt="Two phones: player overview and the recent matches list" width="400" /></td>
  </tr>
</table>

> The demo runs on a single AWS EC2 instance and may be unavailable if the instance is stopped.

## Features

**Player Dashboard** — Tabbed profile (Overview, Champions) with ranked badges, win/loss streaks and favorites. Readable, shareable URLs (`/player/NA/Name/Tag`), the same header with search and navigation on every page, and layouts that work down to phone width

**Favorites** — Logged-in users see their saved players on the home page as a League-client-style row: profile icon, rank crest, full rank name and the last 5 ranked games. Removing one can be undone for a few seconds

**Match History** — Match cards with champion icons, KDA, items, runes and summoner spells. Expandable 10-player scoreboards, Arena mode with augment icons, and a shareable page for every match ("Open match page" / "Copy link")

**Performance Analytics** — LP chart with current rank, LP change and peak over the selected range; rolling win rate, KDA and damage trends with moving averages; per-champion stats

**Leaderboard** — Challenger, Grandmaster and Master ladders per region. Click any player to open their profile

**Live Game** — The current match of any player who is in game: champions, ranks and teams (Riot Spectator API)

**Multi-Search** — Look up to 5 players at once, or paste lines straight from the champ select chat, to compare ranks, main champions and recent games. The search is kept in the URL, so it can be shared

**Who Threw?** — One button on a match page plays a full-screen show, read aloud by the browser: who threw the game, who fed and who tried their best (on a win: who got carried). English by default, or Chinese. Needs a free account. Just for fun: it judges one game, names champions rather than players, and keeps no scores or rankings

**AI Match Analysis** (in testing, visible only to admins and existing subscribers) — Click the sparkle button on a match to chat about it. Answers stream in as they're written (Server-Sent Events); the prompt is built on the server from the match data

**Feedback** — A Feedback button on every page (in the header on wider screens, floating in the corner on phones) sends bug reports and ideas (with the page they came from) straight to the database, and emails each one to the maintainer when `FEEDBACK_NOTIFY_EMAIL` is set. Admins read and resolve them in an inbox reached from the account menu; to everyone else the inbox doesn't exist (404)

**Accounts** — Username/password or Google/Discord sign-in. Signed-in users can change their username and link Google or Discord to an existing account to sign in with it. Without an account, everything except "Who threw?" and favorites is available

**Usage Analytics** — Admins see visitors (new and returning), feature use, pages, referrers and recent activity at `/admin/usage`, plus a daily summary email. Events are written in the background, capped per day and kept for 180 days (the visitors in purged events are archived, so the all-time count on the README badge never shrinks). Only what a visitor chose to do counts as feature use: loads the page makes by itself (the home page's leaderboard preview, the live-game check when a player page opens) are marked and skipped, and API calls without the site's visitor id (scripts posing as a browser) are left out. A visitor counts only once the browser reports a real interaction (pointer, key, wheel or touch; events a script dispatches are ignored); the ones that never interact are shown separately as left out. Every 15 minutes the server compares the last hour's new visitors with the week before, and on a spike emails how many interacted, so a scraper and a real rush look different

**Legal pages** — Terms of Service (`/terms`) and Privacy Policy (`/privacy`), linked from a footer on every page along with Riot's required notice

**Subscriptions** — FREE and PRO via Stripe. PRO ($4.99/month) adds AI match coaching; everything else is free. Stripe is in test mode, so checkout takes Stripe's test cards and nothing is actually charged. While PRO is in testing (until the Riot production key is approved), the upgrade banner, the AI button and checkout are shown only to admins and existing subscribers, and admins can use the AI chat without subscribing

## Architecture

```mermaid
graph LR
    User["Browser<br/>React SPA"]
    CF["Cloudflare<br/>TLS, CDN, bot protection"]

    subgraph EC2["AWS EC2 (Docker)"]
        Nginx["nginx<br/>rate limits, security headers"]
        App["Spring Boot app<br/>blue / green container"]
        DB[("PostgreSQL<br/>Flyway migrations")]
        Redis[("Redis<br/>Riot API cache")]
    end

    Riot["Riot Games API"]
    OpenAI["OpenAI API"]
    Stripe["Stripe"]
    OAuth["Google / Discord<br/>sign-in"]
    DDragon["DDragon / CommunityDragon<br/>game images"]

    User --> CF --> Nginx --> App
    App --> DB
    App --> Redis
    App --> Riot
    App -->|"streaming"| OpenAI
    App -->|"checkout, webhooks"| Stripe
    App --> OAuth
    User -.->|"icons"| DDragon
```

The React app is built into the Spring Boot image and served by it, so one container serves both the site and the API. nginx sits in front of it, and Cloudflare in front of nginx.

### Who threw?

```mermaid
flowchart LR
    Match["Match data +<br/>timeline"] --> Agent["Agent<br/>(OpenAI)"]
    Agent -->|"looks up lanes, deaths, items,<br/>early kills, objectives"| Tools["Lookup tools<br/>(numbered facts)"]
    Tools --> Agent
    Agent -->|"verdict + evidence ids"| Check{"Server check"}
    Check -->|"rejected: 1 retry"| Agent
    Check -->|"passes"| Store[("Stored")]
    Check -->|"fails twice"| Rules["Rule-based verdict"]
    Rules --> Store
```

- **The agent decides what to look at.** It gets one line per player, then calls tools for whatever it finds suspicious: at most 12 lookups and 7 model calls per match, and no new call after 30 seconds.
- **Its claims are checked.** Every fact it is told has an id. A verdict is rejected if it cites a fact that doesn't exist or is about someone else, contains a number that isn't in the facts about that champion (or gives a player the wrong kills or deaths), or blames a player the stats clear. This checks numbers and evidence, not the wording of the jokes.
- **It always answers.** With OpenAI down or a limit reached, a rule-based verdict (each player against their lane opponent) takes over.
- **A cheap model investigates, a strong one writes the jokes.** GPT-6 Luna finds the culprit, GPT-6.3 Astra writes the lines: about $0.04 per match, stored so it is paid once. Two people opening the same match at once share one verdict.
- **It's private.** OpenAI gets champions and match statistics, never player names or ids.

## Testing

| Suite | Count | Tool | What it covers |
|-------|------:|------|----------------|
| Frontend unit | 604 | Vitest, React Testing Library | Components, pages, hooks, utilities, API client |
| Backend unit | 555 | JUnit, MockMvc, Mockito | Controllers (`@WebMvcTest` with mocked services) and services (Mockito), no database |
| Backend integration | 36 | Testcontainers | Real PostgreSQL with the Flyway migrations: auth, account linking, favorites, subscriptions, feedback, usage analytics, match verdicts, AI spending limits |
| End-to-end | 22 | Playwright | 11 user journeys, each on desktop and phone |
| Smoke | 3 | Playwright | The live site, right after each deploy |

Everything except the smoke tests runs in CI on every pull request and push. Backend line coverage must stay at 70% or more (JaCoCo; currently 81%).

**End-to-end tests** (`frontend/e2e`) run the production build in Chromium. The API is served from fixtures and every request outside the app is blocked, so the tests are deterministic and never depend on Riot. They cover:

- search → player page → expand a match → its own page → back
- pasting a full Riot ID (`Name#Tag`) into the search box
- an unknown player, with other regions to try
- switching between players
- leaderboard paging, kept in the URL across a reload
- favorites: remove, then undo
- the "Who threw?" show, from the button to the last scene
- the 404 page
- no sideways scrolling on the home, player and leaderboard pages

The tests were checked to fail when the feature they cover is broken.

**Smoke tests** (`frontend/smoke`) use real data on the live site: the backend answers, the home page loads, and a leaderboard player's page shows their matches.

<details>
<summary>Frontend unit tests by area</summary>

| Area | Count | Examples |
|------|------:|----------|
| Components | 280 | MatchList, RoastShow, ScoreboardTable, FavoritesList, PerformanceModal, ProfileHeader, OverviewTab, ChampionsTab |
| Utilities | 120 | `playerInsights`, `trends`, LP conversion and chart axes, URL helpers |
| Pages and routing | 118 | HomePage, PlayerPage, MatchDetailPage, LeaderboardPage, MultiSearchPage, AdminFeedbackPage, LegalPage |
| API client | 57 | Token handling, login/register, error parsing, reading the AI stream |
| Hooks | 29 | `usePageTracking`, `useAuth`, `useBodyScrollLock`, `useIsMobile`, `useTabNavigation`, `useDocumentTitle` |

</details>

### Running the tests

```bash
# Backend
cd backend
./mvnw test      # unit tests (no Docker needed)
./mvnw verify    # unit + integration tests (needs Docker for Testcontainers)

# Frontend
cd frontend
npm test                          # unit tests
npm run test:coverage             # with a coverage report
npm run build && npm run test:e2e # end-to-end (first time: npx playwright install chromium)
```

## Security

The backend was reviewed by hand, and CodeQL scans the Java, TypeScript and workflow code on every push (extended security queries, **0 open alerts**; false positives are dismissed with a written reason).

| Risk | How it's handled |
|------|------------------|
| Stolen or forged logins | Passwords hashed with BCrypt (limited to 72 bytes, BCrypt's maximum, so longer ones are rejected instead of silently cut short); JWTs signed with HS256 (32+ byte secret required) and valid for 24 hours |
| Reading or changing another user's data | Every favorites, search-history and subscription query is scoped to the logged-in user |
| Login CSRF through Google/Discord sign-in | The sign-in `state` is single-use, expires after 5 minutes, and must match an HttpOnly, SameSite=Lax cookie set in the browser that started the sign-in |
| Account takeover through OAuth | Only provider-verified emails are used to link accounts |
| Login tokens leaking into logs | After OAuth sign-in the token is passed in the URL fragment (`#token=`), which browsers never send to the server |
| Getting PRO without paying | PRO is granted only by Stripe webhooks with a verified signature |
| Running up the OpenAI bill | "Who threw?" needs a free account, and new verdicts are capped at 10 per day per account (by account id, so a new username doesn't help) and 30 per day and 300 per month across the site; past that, the free rule-based verdict is used. A match is paid for once per team, and one account can have 3 requests running at a time. The site-wide counts are in the database, so restarts don't reset them, and if a request can't be counted it isn't made. The AI chat is capped on its own: 20 requests per hour per user, 300 per day across the site, and requests are size-checked before they reach OpenAI (at most 20 messages, user messages up to 1,000 characters, only `user`/`assistant` roles so a client can't inject its own system prompt) |
| Feedback spam | 5 messages per hour per IP and 200 per day across the site (counted in the database, so restarts don't reset it), a hidden honeypot field that only bots fill in, and length and email checks |
| Finding the admin inbox | Admins are listed in `ADMIN_USERNAMES`; the admin API and page answer 404 to everyone else, logged in or not, and the menu link only appears for admins |
| Leaking the maintainer's email | The notification address and SMTP login live only in server environment variables; the browser never sees them. The email is sent on a background thread, so a slow or failing mail server can't slow down or break a submission |
| Password guessing | The backend allows 5 login or registration attempts per minute per IP |
| Scripts draining the Riot API quota | nginx allows each visitor 10 API requests per second (bursts of 50). A scraper spread over thousands of IPs gets past that, so pages also fall back to their last cached copy when the quota runs out, and an alert email goes out on unusual spikes |
| Scrapers driving a real browser through residential proxies | A Cloudflare custom rule challenges the fingerprint of the one seen on Dec 11; usage analytics count a visitor only after a real (trusted) interaction, so such scrapers don't inflate the numbers |
| Spoofed visitor IPs | The real IP is read from Cloudflare's `CF-Connecting-IP`, and only trusted on requests from Cloudflare's own address ranges |
| Bypassing Cloudflare by hitting the server's IP | The EC2 security group accepts web traffic only from Cloudflare's address ranges; SSH accepts only the owner's IP, plus the deploy job's runner for the few minutes of a deploy (added and removed through a narrow IAM role over GitHub OIDC, no stored AWS keys); no other ports are open |
| Surprise cloud bills | An AWS budget emails at 85% and 100% of $50/month (and when the forecast passes $50), and Cost Anomaly Detection emails when any service costs $3 or more above normal; the OpenAI account is prepaid with auto-reload off and has a hard limit of $15/month |
| Running the server out of memory via sign-in | Pending sign-ins are capped at 10,000 and expired ones are cleared every minute |
| Cross-site scripting, clickjacking | React escapes rendered content; CSP, HSTS, `X-Frame-Options: DENY`, `nosniff` and a strict referrer policy are set by nginx |
| Malicious input | Riot IDs and other values are percent-encoded before they go into Riot API paths, so `../` can't reach a different endpoint; IDs, names and counts are validated, and malformed requests get a 4xx error instead of a 500 |
| SQL injection, forged log entries | Parameterized JPQL only; line breaks are removed from request values before they're logged |
| Vulnerable or compromised dependencies | Dependabot updates npm, Maven, Docker and Actions weekly; third-party Actions are pinned to commit hashes; workflows get a read-only token by default; `npm audit` reports 0 issues |

One deliberate trade-off: the CSP still allows inline scripts, because Cloudflare's bot detection injects one that changes on every request. The app itself ships no inline scripts, and keeping bot protection was judged worth more (the reasoning is also in `nginx.conf`).

## Deployment

### CI/CD pipeline

GitHub Actions (`.github/workflows/ci-cd.yml`). On every pull request and push to `master`:

1. **Frontend:** lint, unit tests, production build, end-to-end tests
2. **Backend:** unit and integration tests, coverage report to Codecov
3. **CodeQL:** security analysis (`.github/workflows/codeql.yml`)

When a push to `master` passes, it continues:

4. **Build** the Docker image and push it to GitHub Container Registry
5. **Deploy** to EC2 over SSH with zero downtime (below)
6. **Smoke-test** the live site

Deploys run one at a time, so two quick pushes can't overlap.

### Zero-downtime deploys

The app runs as one of two containers, `lol-tracker-blue` or `lol-tracker-green`. A deploy:

1. Pulls the new image while the current version keeps serving
2. Starts the new version in the other slot, next to the current one
3. Waits for it to pass a health check. **If it never does, it's removed and the current version keeps serving**
4. Checks the new nginx config in a throwaway container, then points nginx at the new version with a graceful reload, so requests in progress finish on the old one
5. Stops the old version

The server has about 1 GB of RAM, so the two Java processes overlap for ~20 seconds using swap. If memory and swap together are ever too low for that, the deploy stops the old version first instead (a short outage rather than running out of memory). Measured during a deploy (a probe hitting `/health` 4 times a second): **0 failed requests out of 1,046**, slowest response 0.50 s.

PostgreSQL and Redis run as Docker containers on the same instance (managed services such as RDS and ElastiCache would work too).

### Running the image elsewhere

```bash
docker build -t lol-tracker .

docker run -p 8080:8080 \
  -e RIOT_API_KEY=your-key \
  -e OPENAI_API_KEY=your-key \
  -e JWT_SECRET=your-secret \
  -e DB_HOST=your-db-host \
  -e DB_NAME=lol_tracker \
  -e DB_USER=postgres \
  -e DB_PASSWORD=your-password \
  -e REDIS_HOST=your-redis-host \
  -e STRIPE_SECRET_KEY=your-stripe-key \
  -e STRIPE_WEBHOOK_SECRET=your-webhook-secret \
  -e STRIPE_PRICE_ID=your-price-id \
  lol-tracker
```

## Tech Stack

### Backend
| Technology | Purpose |
|------------|---------|
| Java 21 / Spring Boot 4.2 | Web framework and REST API (built and run on Java 25 in production) |
| Spring Security + JWT | Stateless authentication (jjwt) |
| Spring Data JPA | Database access (repositories) |
| PostgreSQL | Relational database |
| Redis 7 | Cache for Riot API responses (cache-aside, per-endpoint TTLs, 24-hour fallback copies, gzip, 64 MB with LRU eviction) |
| Flyway | Database schema migrations |
| Spring WebClient | Reactive HTTP client for OpenAI streaming |
| Stripe Java SDK | Payments and subscription management |
| Springdoc OpenAPI | Swagger UI and API documentation |
| Testcontainers | Integration tests with real PostgreSQL |
| JaCoCo | Coverage enforcement (70% minimum) |

### Frontend
| Technology | Purpose |
|------------|---------|
| React / TypeScript | UI framework with type safety |
| Vite | Dev server and bundler |
| React Router | Client-side routing |
| Recharts | Charts |
| Vitest + React Testing Library | Unit and component tests |
| Playwright | End-to-end tests in a real browser (desktop and phone) |

### Infrastructure & DevOps
| Technology | Purpose |
|------------|---------|
| Docker | Multi-stage image (Node 24 build, Maven + Java 25 build, Java 25 JRE runtime, non-root user) |
| GitHub Actions | CI/CD: lint, tests, E2E, build, deploy, smoke tests |
| GitHub Container Registry | Image registry |
| AWS EC2 | Single instance running the app, PostgreSQL, Redis and nginx in Docker |
| nginx | Reverse proxy, security headers, per-visitor rate limits, zero-downtime switchover |
| Cloudflare | TLS, CDN, bot protection |
| CodeQL | Static security analysis |
| Dependabot | Weekly dependency updates |

### External APIs
- **[Riot Games API](https://developer.riotgames.com)** — Account, match, ranked, summoner and live game (spectator) data
- **[OpenAI API](https://platform.openai.com)** — GPT-6 Luna for the "Who threw?" agent (Responses API with function calling) and AI match analysis, GPT-6.3 Astra for its jokes
- **[Stripe API](https://stripe.com)** — Checkout, subscription lifecycle and webhooks
- **[DDragon CDN](https://ddragon.leagueoflegends.com)** — Champion, item, spell and profile icons
- **[Community Dragon](https://communitydragon.org)** — Ranked tier icons, Arena augment icons

## Running Locally

### Quick start (Docker Compose)

```bash
# 1. Clone and configure
git clone https://github.com/jianweicheng0822/lol-tracker.git
cd lol-tracker
cp .env.example .env   # Edit .env with your API keys

# 2. Start PostgreSQL + Redis + app
docker compose up --build

# 3. Open the app and API docs
#    App:     http://localhost:8080
#    Swagger: http://localhost:8080/swagger-ui.html
```

### Manual setup

**Prerequisites**
- Java 21+ (production and CI use Java 25)
- Node.js 20.19+ (production and CI use Node 24)
- PostgreSQL 16+ and Redis 7 (or run them in Docker, below)
- Docker (for the backend integration tests)
- [Riot API Key](https://developer.riotgames.com) and [OpenAI API Key](https://platform.openai.com/api-keys)

```bash
# Start PostgreSQL and Redis (via Docker or local install)
docker run -d --name lol-pg -p 5432:5432 \
  -e POSTGRES_DB=lol_tracker -e POSTGRES_PASSWORD=postgres \
  postgres:16-alpine
docker run -d --name lol-redis -p 6379:6379 redis:7-alpine \
  redis-server --requirepass changeme

# Backend — starts at http://localhost:8080
cd backend
./mvnw spring-boot:run

# Frontend — starts at http://localhost:5173 (calls backend directly)
cd frontend
npm install
npm run dev
```

### Environment variables

Create a `backend/.env` file (or set env vars). The backend uses [spring-dotenv](https://github.com/paulschwarz/spring-dotenv) to load `.env` files automatically. For Docker Compose, the root `.env` file is used instead.

| Variable | Required | Default | Description |
|----------|----------|---------|-------------|
| `RIOT_API_KEY` | Yes | — | Riot Games API key |
| `OPENAI_API_KEY` | Yes | — | OpenAI API key for the AI features |
| `JWT_SECRET` | Yes | — | Secret for signing JWTs (min 32 chars; startup fails if missing or shorter) |
| `REDIS_HOST` | No | `localhost` | Redis host (used for Riot API response caching) |
| `REDIS_PASSWORD` | No | `changeme` | Redis password (must match the Redis server) |
| `DB_HOST` | No | `localhost` | PostgreSQL host |
| `DB_PORT` | No | `5432` | PostgreSQL port |
| `DB_NAME` | No | `lol_tracker` | PostgreSQL database name |
| `DB_USER` | No | `postgres` | PostgreSQL username |
| `DB_PASSWORD` | No | `postgres` | PostgreSQL password |
| `CORS_ORIGIN` | No | `http://localhost:5173` | Allowed CORS origin (single origin; must match where the frontend is served) |
| `APP_BASE_URL` | No | `http://localhost:5173` | Public frontend URL used for Stripe Checkout redirects |
| `STRIPE_SECRET_KEY` | No | — | Stripe secret key (required for PRO subscriptions) |
| `STRIPE_WEBHOOK_SECRET` | No | — | Stripe webhook signing secret |
| `STRIPE_PRICE_ID` | No | — | Stripe Price ID for the PRO plan |
| `AI_DAILY_LIMIT` | No | `300` | Maximum AI analysis requests per UTC day across all users |
| `ROAST_DAILY_LIMIT` | No | `30` | Maximum new AI "Who threw?" verdicts per UTC day across all users |
| `ROAST_MONTHLY_LIMIT` | No | `300` | The same per UTC month |
| `ROAST_WRITER_MODEL` | No | `gpt-6.3-astra` | OpenAI model that writes the "Who threw?" lines |
| `OPENAI_MODEL` | No | `gpt-6-luna` | OpenAI model for the AI features |
| `ADMIN_USERNAMES` | No | — | Comma-separated usernames that can read feedback at `/admin/feedback` |
| `FEEDBACK_DAILY_LIMIT` | No | `200` | Maximum feedback messages saved per UTC day across all users |
| `FEEDBACK_NOTIFY_EMAIL` | No | — | Where to email new feedback and the daily usage summary; empty means both are only saved to the database |
| `METRICS_DIGEST_EMAIL` | No | `FEEDBACK_NOTIFY_EMAIL` | Send the daily usage summary somewhere else |
| `METRICS_ZONE` | No | `America/Denver` | Time zone that usage days and the 08:00 summary follow |
| `METRICS_DIGEST_CRON` | No | `0 0 8 * * *` | When the daily summary is sent |
| `METRICS_DAILY_LIMIT` | No | `20000` | Maximum usage events recorded per day |
| `METRICS_RETENTION_DAYS` | No | `180` | How long usage events are kept |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | No | — | SMTP login for those emails (Gmail by default; use an App Password, not the account password) |
| `MAIL_HOST` / `MAIL_PORT` | No | `smtp.gmail.com` / `587` | SMTP server, if not Gmail |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | No | — | Google OAuth credentials (required for Google sign-in) |
| `DISCORD_CLIENT_ID` / `DISCORD_CLIENT_SECRET` | No | — | Discord OAuth credentials (required for Discord sign-in) |

> **Windows tip:** variables set globally in your OS environment (e.g. a leftover `DB_PORT` or `DB_PASSWORD` from another project) override both these defaults and `docker compose`'s `${VAR:-default}` fallbacks. If you see `Connection to localhost:<port> refused` or `password authentication failed`, check for conflicting system/user environment variables.

## API Reference

Interactive Swagger UI is available at `/swagger-ui.html` when the app is running.

<details>
<summary>All endpoints</summary>

| Domain | Method | Endpoint | Description |
|--------|--------|----------|-------------|
| Auth | POST | `/api/auth/register` | Register new user, returns JWT |
| | POST | `/api/auth/login` | Login, returns JWT |
| | PUT | `/api/auth/username` | Change your username, returns a new JWT |
| OAuth2 | GET | `/api/oauth2/{provider}/authorize` | Start Google/Discord sign-in (sets the state cookie, redirects) |
| | GET | `/api/oauth2/{provider}/callback` | Provider callback; redirects to the app with a JWT |
| | GET | `/api/oauth2/providers` | Which sign-in providers are configured |
| | POST | `/api/oauth2/{provider}/link` | Start linking Google/Discord to the logged-in account |
| | GET | `/api/oauth2/accounts` | Whether the account has a password, and its linked providers |
| Summoner | GET | `/api/summoner` | Resolve Riot ID to account |
| | GET | `/api/summoner/by-puuid` | Resolve PUUID to account |
| Matches | GET | `/api/matches/recent` | Recent match IDs |
| | GET | `/api/matches/summary` | Match summaries with KDA and rosters |
| | GET | `/api/matches/detail` | Raw match detail from Riot API |
| | GET | `/api/matches/full-detail` | Parsed match detail with all participants |
| Stats | GET | `/api/stats` | Aggregated player statistics |
| Ranked | GET | `/api/ranked` | Ranked entries (Solo/Duo, Flex) |
| Favorites | GET | `/api/favorites` | List all favorites |
| | POST | `/api/favorites` | Add a player to favorites |
| | DELETE | `/api/favorites/{puuid}` | Remove a favorite |
| | GET | `/api/favorites/check/{puuid}` | Check if player is favorited |
| Search History | GET | `/api/search-history` | Recent searches of the logged-in user |
| | POST | `/api/search-history` | Record a search |
| | DELETE | `/api/search-history` | Remove one entry |
| | DELETE | `/api/search-history/all` | Clear history |
| Trends | GET | `/api/trends/champions` | Per-champion aggregated stats |
| | GET | `/api/trends/matches` | Per-match trend data points |
| | GET | `/api/trends/lp` | LP progression history |
| Global | GET | `/api/global/champions` | Global champion pick/win rates |
| | GET | `/api/global/overview` | Global aggregate stats |
| AI | POST | `/api/analyze` | AI match analysis (sync, PRO or admin) |
| | POST | `/api/analyze/stream` | AI match analysis (SSE streaming, PRO or admin) |
| | POST | `/api/roast` | "Who threw?" verdict for one team in a match (stored after the first request) |
| Subscription | GET | `/api/tier` | Get current user's subscription tier |
| | GET | `/api/subscription` | Get subscription details |
| | POST | `/api/subscription/cancel` | Cancel subscription at period end |
| Checkout | POST | `/api/checkout/session` | Create Stripe Checkout session |
| | POST | `/api/checkout/portal` | Create Stripe Customer Portal session |
| Feedback | POST | `/api/feedback` | Send feedback (bug, idea or other) |
| | GET | `/api/admin/status` | Whether the logged-in user is an admin |
| | GET | `/api/admin/feedback` | Latest feedback (admins only) |
| | PUT | `/api/admin/feedback/{id}` | Mark feedback resolved or open (admins only) |
| Usage | POST | `/api/nav` | Record a page view (named so ad blockers don't drop it) |
| | GET | `/api/admin/usage` | Visitors, feature use, pages and referrers (admins only) |
| | GET | `/api/stats/visitors-badge` | Unique-visitor count as a shields.io badge (the only public usage number; refreshed hourly) |
| Leaderboard | GET | `/api/leaderboard` | Regional ranked leaderboard (Challenger/Grandmaster/Master) |
| Live Game | GET | `/api/live-game` | Active game data via Spectator API |
| Multi-Search | POST | `/api/multi-search` | Batch player lookup |
| Webhook | POST | `/api/stripe/webhook` | Stripe webhook handler |
| Health | GET | `/health` | Health check |

</details>

## Database

PostgreSQL with Flyway-managed migrations. The schema is validated at startup (`ddl-auto=validate`), so Flyway is the single source of truth for DDL.

<details>
<summary>Migrations</summary>

| Migration | Description |
|-----------|-------------|
| `V1__init_schema.sql` | Initial schema: `app_users`, `favorite_players`, `match_records`, `lp_snapshots` |
| `V2__add_auth_fields.sql` | Adds `username` and `password` columns to `app_users` |
| `V3__add_tracked_players.sql` | Adds `tracked_players` table for background match ingestion |
| `V4__add_user_id_to_favorites.sql` | Links `favorite_players` to `app_users` with foreign key |
| `V5__add_stripe_fields.sql` | Adds Stripe customer ID, subscription ID, and status to `app_users` |
| `V6__add_composite_match_index.sql` | Adds composite index on `match_records` for query performance |
| `V7__add_search_history.sql` | Adds `search_history` table for per-user recent searches |
| `V8__add_oauth_accounts.sql` | Adds `email` to `app_users` and `oauth_accounts` table for Google/Discord login |
| `V9__add_feedback.sql` | Adds `feedback` table for messages sent from the feedback form |
| `V10__add_usage_events.sql` | Adds `usage_events` table for page views and feature use |
| `V11__add_released_usernames.sql` | Holds a username given up by a rename for 24 hours, so nobody else can take it while old tokens still carry it |
| `V12__add_archived_visitors.sql` | Keeps the visitors whose events were purged after 180 days, so the all-time visitor count never shrinks |
| `V13__add_engaged_events.sql` | Visitors count only after a real interaction: marks past visitors as interacted, except the Dec 11 scraper |
| `V14__add_match_roasts.sql` | Stores "Who threw?" verdicts and the tokens they used, one per team per match |
| `V15__add_ai_usage.sql` | Counts paid AI requests per feature per day, so a restart doesn't hand out a fresh allowance |

</details>

## Project Structure

```
lol-tracker/
├── .github/
│   ├── workflows/ci-cd.yml     # Tests, E2E, build, blue/green deploy, smoke tests
│   ├── workflows/codeql.yml    # CodeQL security scanning
│   └── dependabot.yml          # Weekly dependency updates
├── docker-compose.yml          # Local dev: PostgreSQL + Redis + app
├── .env.example                # Env var template
├── Dockerfile                  # Multi-stage build
├── nginx.conf                  # Production nginx: real client IP, rate limits, security headers
├── backend/
│   ├── src/main/java/com/jw/backend/
│   │   ├── *Controller.java    # REST endpoints (Javadoc on all public methods)
│   │   ├── controller/         # Stripe checkout and webhook controllers
│   │   ├── SpaForwardingController.java  # Forwards non-API routes to React SPA
│   │   ├── security/           # JWT filter, SecurityConfig, JwtUtil
│   │   ├── config/             # OpenApiConfig (Swagger/OpenAPI)
│   │   ├── service/            # Business logic layer
│   │   ├── repository/         # Spring Data JPA interfaces
│   │   ├── entity/             # JPA entities (AppUser, MatchRecord, etc.)
│   │   ├── dto/                # Immutable records for API transport
│   │   ├── metrics/            # Usage analytics: event recording, admin report, daily email
│   │   ├── roast/              # "Who threw?": agent, lookup tools, verdict check, rule-based fallback
│   │   ├── seo/                # Page titles and descriptions for search engines, sitemap
│   │   ├── region/             # Riot region routing/platform mappings
│   │   ├── util/               # LogSanitizer, PlayerFields (input validation)
│   │   └── exception/          # Global exception handler + custom exceptions
│   ├── src/main/resources/
│   │   ├── application.properties
│   │   └── db/migration/       # Flyway SQL migrations
│   └── src/test/
│       ├── java/.../integration/  # Testcontainers integration tests
│       └── resources/             # Test config (Flyway disabled, mocked keys)
└── frontend/
    ├── e2e/                    # Playwright end-to-end tests (mocked API)
    ├── smoke/                  # Playwright smoke tests against the live site
    └── src/
        ├── api.ts              # JWT token management + API client
        ├── types.ts            # Shared TypeScript interfaces
        ├── hooks/              # Custom React hooks (useAuth, useTabNavigation, ...)
        ├── utils/              # DDragon helpers, LP conversion, trend math
        ├── components/         # Reusable UI components (JSDoc documented)
        └── pages/              # Route-level page components
```

## License

This project is for educational purposes.

---

Built with the [Riot Games API](https://developer.riotgames.com), [OpenAI API](https://platform.openai.com), and [Stripe](https://stripe.com)

LoL Tracker isn't endorsed by Riot Games and doesn't reflect the views or opinions of Riot Games or anyone officially involved in producing or managing Riot Games properties. Riot Games, and all associated properties are trademarks or registered trademarks of Riot Games, Inc.

# Job Application Agent

A Spring Boot multi-agent workflow that finds Java backend openings, tailors your resume and an email for each one, **waits for your approval**, sends from your Gmail, and handles follow-ups.

```
07:30  Follow-up agent   replies? → REPLIED · follow-up due? → draft reply in same thread
08:00  Discovery agent   JSearch API + LinkedIn/Naukri alert emails → LLM extract + match score
08:30  Prep agent        tailored resume PDF + email → Gmail DRAFT (nothing sent)
09:00  Digest            email to you: N drafts, N follow-ups, replies, portal-only matches
  you  Review            /review page, or Approved = Y/N in the Google Sheet, or edit in Gmail
10–18  Sender (weekdays) sends only what you approved, max 15/day
```

All state lives in MySQL; the Google Sheet is a live view you can also approve from (and export to .xlsx).

## Status flow

`NEW → PENDING_REVIEW → APPROVED → SENT → FOLLOWUP_PENDING_REVIEW → FOLLOWUP_APPROVED → SENT … → REPLIED / CLOSED`
Side exits: `SKIPPED` (match score < 60), `PORTAL_ONLY` (no HR email in the JD — apply via the link), `REJECTED` (you said no, or deleted the Gmail draft).
Transitions are enforced in `JobStatus`; an illegal jump throws.

## Setup (≈30 min)

**1. Prereqs:** Java 21, Maven, MySQL 8 running locally.

**2. Google Cloud (Gmail + Sheets)**
1. console.cloud.google.com → new project → enable **Gmail API** and **Google Sheets API**.
2. OAuth consent screen → External → add yourself as a test user.
3. Credentials → Create OAuth client ID → **Desktop app** → download JSON → save as `secrets/credentials.json`.
4. Create a Google Sheet with a tab named `Jobs`; copy the ID from its URL (`/d/<THIS>/edit`).

On first start a browser opens for consent (port 8888); the token is cached in `secrets/tokens`.

**3. Job data**
- rapidapi.com → subscribe to **JSearch** (free tier) → copy the key.
- On LinkedIn and Naukri, create job alerts for "Java Backend Developer" (your cities, 1–4 yrs) delivered to the same Gmail. The agent reads those emails — no scraping.

**4. LLM:** an Anthropic API key (or swap the starter in `pom.xml` for `spring-ai-starter-model-openai`).

**5. Your resume:** `src/main/resources/master-resume.json` already holds your current resume. Add extra bullets or skills any time; every role, project and bullet needs a unique `id`. The PDF layout (`templates/resume.html`) matches your existing LaTeX-style resume.

**Exact font (optional):** your original uses Latin Modern / Computer Modern. OpenHTMLtoPDF embeds only `.ttf` fonts, so download the **CMU Serif** TTFs (Computer Modern Unicode) and save them in `./fonts` as `serif-regular.ttf`, `serif-bold.ttf`, `serif-italic.ttf`, `serif-bolditalic.ttf`. Without them the PDF falls back to Times, which looks close but not identical.

**6. Run**
```bash
export ANTHROPIC_API_KEY=...  RAPIDAPI_KEY=...  SHEET_ID=...
export CANDIDATE_EMAIL=you@gmail.com  DB_USER=root  DB_PASSWORD=...
mvn spring-boot:run
```

## First run — do it by hand, in this order

`agent.send.dry-run` is **true** by default: the sender logs what it would send and sends nothing.

```bash
curl -X POST localhost:8080/api/agents/discovery/run   # check the sheet: are the scores sensible?
curl -X POST localhost:8080/api/agents/prep/run        # check Gmail Drafts + output/resumes/*.pdf
open http://localhost:8080/review                      # approve one
curl -X POST localhost:8080/api/agents/send/run        # dry run: check the log
```
When drafts and resumes look right for a few days, set `dry-run: false`. Send a first real one to a friend's address by editing the draft's To: field.

Other endpoints: `followup`, `digest`, `sheet-pull`, and `pipeline` (follow-up → discovery → prep → digest in one go).

## Safety rails built in
- **Nothing reaches a recruiter without your approval.** Only `SendAgent` sends, and only `APPROVED`/`FOLLOWUP_APPROVED` rows.
- **Your edits win:** the sender sends the Gmail draft as it currently is. Deleting the draft = reject.
- **No invented contacts:** an HR email is kept only if it literally appears in the JD text (`JdAnalyzer`).
- **No invented experience:** tailored skills must exist in your master list; bullets must reference real bullet ids (`ResumeTailor`). Anything else is dropped and logged.
- **Deliverability:** daily cap (15), weekday business hours only, follow-ups threaded as replies, 5 + 7 day spacing, max 2, then CLOSED. A reply at any point stops everything for that job and deletes any pending follow-up draft.

## Where to extend
| Want | Do |
|---|---|
| More sources | implement `JobSource` (Adzuna, SerpAPI Google Jobs, company RSS) |
| Telegram/Slack ping instead of digest email | new notifier in `DigestService` |
| Approve from phone | already works: the Sheet's Approved column is pulled every 15 min |
| Stricter fit | raise `discovery.min-match-score`, tune `prompts/analyze-jd.md` |
| Different resume look | edit `templates/resume.html` (keep it well-formed XHTML) |

## Code map
```
config/        AgentProperties, GoogleConfig (OAuth, Gmail, Sheets), LlmConfig
domain/        Job entity, JobStatus state machine, JobRepository
discovery/     JobSource, JSearchSource, AlertEmailSource, JdAnalyzer, DiscoveryAgent
prep/          MasterResume, ResumeTailor, ResumeRenderer, EmailDrafter, PrepAgent
review/        DigestService, ReviewController (/review), SendAgent
followup/      FollowUpAgent
gmail/         GmailService (drafts, send, thread replies, search)
sheet/         SheetSync (DB → Sheet push, Approved Y/N pull)
orchestration/ AgentScheduler (crons + /api/agents/{name}/run, single lock)
resources/     application.yml, prompts/*.md, templates/resume.html, templates/review.html, master-resume.json
```

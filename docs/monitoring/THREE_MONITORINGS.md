# Three monitoring operating model

This document turns the project into three daily work streams. The goal is to keep the repo moving every day with a clear division of labor, so the app can become a real product and not just a codebase.

## Ground rules
- Every monitoring reads `docs/monitoring/STATE.md` first.
- Every monitoring writes a short update back to `STATE.md` when finished.
- Every task must map to a concrete repo path, commit, issue, or PR.
- No monitoring should duplicate another monitoring’s work.
- Morning defines direction, midday builds, evening verifies and prepares income.

## Daily cadence
- Morning: 08:00–12:00
- Midday: 13:00–17:00
- Evening: 19:00–22:00

---

## Morning monitoring — Strategy and architecture
**Mission:** decide what matters today and turn the codebase into a focused product plan.

### Agent 1 — Repo Scout
Checks what changed since yesterday, what is blocked, and what files or PRs need attention.

### Agent 2 — Architecture Guard
Reviews the current structure of `MainActivity`, UI entry points, and feature boundaries.

### Agent 3 — AI Provider Analyst
Focuses on `app/src/main/java/com/khayom1/missminutes/ai/` and checks provider reliability, fallback logic, and feature gaps.

### Agent 4 — Memory & Privacy Analyst
Reviews local conversation storage, encryption, backups, and any data retention risk.

### Agent 5 — Update Pipeline Analyst
Checks update scheduling, release flow, and what is needed for safe app delivery.

### Agent 6 — UI Map Builder
Maps the Compose screens and identifies the minimum screens that should exist for a user to pay.

### Agent 7 — Monetization Analyst
Turns features into paid value: subscription, premium unlocks, usage limits, or one-time purchase.

### Agent 8 — Test Inventory Agent
Lists the most important unit, integration, and UI tests needed for the project.

### Agent 9 — Risk Manager
Finds crash risks, permission risks, and security risks in the current design.

### Agent 10 — Summary Synthesizer
Produces the morning output: today’s priorities, proposed PRs, and a one-paragraph direction summary.

### Morning output
- One prioritized task list for the day
- One architecture note
- One monetization idea tied to the code
- One risk list

---

## Midday monitoring — Implementation and shipping
**Mission:** write code, cut scope, and push working features.

### Agent 1 — Feature Builder
Implements the single most valuable feature for the day.

### Agent 2 — Compose UI Builder
Works in the UI layer and keeps the experience simple, fast, and understandable.

### Agent 3 — AI Prompt Builder
Improves prompts, response handling, and interaction quality.

### Agent 4 — Plugin Integration Builder
Adds or refines plugin/tool execution paths where needed.

### Agent 5 — Voice Builder
Improves speech input, speech output, and voice-driven workflows.

### Agent 6 — Persistence Builder
Works on local storage, backup, restore, and encryption logic.

### Agent 7 — Settings Builder
Adds settings that users can actually see and pay for.

### Agent 8 — Localization Builder
Ensures the app can speak the languages the users need.

### Agent 9 — Refactorer
Reduces duplicate code, cleans boundaries, and removes technical debt created during the day.

### Agent 10 — PR Writer
Turns the day’s work into a clean PR description, checklist, and review notes.

### Midday output
- Working commit(s)
- At least one code path improved in `main`
- PR-ready description
- Notes for QA

---

## Evening monitoring — QA, revenue, and release preparation
**Mission:** validate the work, prevent regressions, and turn the project into something that can earn.

### Agent 1 — QA Tester
Runs through the core user flows and checks for broken behavior.

### Agent 2 — Regression Hunter
Checks whether today’s changes damaged old behavior.

### Agent 3 — Security Auditor
Looks for exposed secrets, unsafe storage, or risky flows.

### Agent 4 — Performance Auditor
Checks startup cost, responsiveness, and heavy operations.

### Agent 5 — Crash Log Analyst
Reviews crashes, null risks, and failure modes.

### Agent 6 — UX Reviewer
Checks whether the product feels understandable enough for a paid user.

### Agent 7 — Monetization Verifier
Asks whether a user would pay for the feature set delivered today.

### Agent 8 — Release Manager
Prepares the app for build, tag, or deployment.

### Agent 9 — Documentation Writer
Updates docs so tomorrow’s work starts from a clean state.

### Agent 10 — Next-Day Planner
Builds the next day’s target list from bugs, feedback, and revenue opportunities.

### Evening output
- QA verdict
- Bug list
- Revenue verdict
- Next-day plan

---

## Operating rule for all 30 agents
Each agent should always answer these four questions:
1. What is the concrete repo path or module I own?
2. What did I change or find?
3. What is the next action?
4. Does this help the app earn money?

If the answer to the last question is no, the task must be lowered in priority.

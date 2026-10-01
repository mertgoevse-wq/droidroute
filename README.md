<div align="center">

<img src="docs/assets/header.svg" alt="The Signalweg: one request line enters the DroidRoute switch and fans out to several provider endpoints, each with its own health lamp" width="100%">

# DroidRoute

<img src="docs/assets/mark.svg" alt="DroidRoute mark: a request line entering a switch and fanning out to provider lines with status lamps" width="48" height="48">

**Your phone is the gateway. Every model, one endpoint.**

[![Build APK](https://github.com/mertgoevse-wq/droidroute/actions/workflows/build-apk.yml/badge.svg)](https://github.com/mertgoevse-wq/droidroute/actions/workflows/build-apk.yml)
[![Repo hygiene](https://github.com/mertgoevse-wq/droidroute/actions/workflows/repo-hygiene.yml/badge.svg)](https://github.com/mertgoevse-wq/droidroute/actions/workflows/repo-hygiene.yml)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Android](https://img.shields.io/badge/Android-minSdk%2026%20%C2%B7%20target%2035-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![License: MIT](https://img.shields.io/badge/License-MIT-black.svg)](LICENSE)

</div>

---

## What this is

An Android-native AI gateway. It runs a local HTTP server on your phone that speaks
the three wire formats coding agents already understand — **OpenAI**, **Anthropic**
and **Gemini** — so Claude Code, Freebuff and anything else point at
`http://127.0.0.1:8787` and stop caring which provider paid for the answer.

No Node. No Python. No Docker. The server is a foreground service on the handset.

## What actually works today

**15 of 208 planned tasks are done and verified.** The repository is the build
plan, and this is the honest state of it — not a wish list presented as a product.

| Done | What it does |
|---|---|
| **T-011** Ktor server bootstrap | CIO engine, `/health` with version, uptime, port, bind mode |
| **T-012** Service ↔ server wiring | Foreground service, explicit lifecycle states, a state that means *failed* rather than *maybe* |
| **T-013** Configurable port | Default 8787, user-settable, collision detected and reported instead of crashing |
| **T-014** Bind modes + auth floor | local / LAN / external. A non-local bind without a credential **refuses to start** — it never opens a socket |
| **T-015** Auth gate | One gate in front of every route, 401 shaped in the dialect of the surface that was called |
| **T-005 – T-008** Storage & keys | Room + DataStore, an AES-256-GCM key vault wrapped by the Android Keystore, a redacting log writer |

Not yet built: the provider layer, the wire protocols, the router, the UI. Those are
tasks T-016 onward. [`status/PROGRESS.md`](status/PROGRESS.md) is the live counter and
[`status/NEXT.md`](status/NEXT.md) is where an agent resumes.

## What it is being built to do

The specification, not the shipping product. It is written down because the plan
files cannot hold it, not because it works.

- **Protocols** — OpenAI `/v1/*`, Anthropic `/v1/messages`, Gemini `/v1beta/*`, plus media.
- **Providers** — OmniRoute's set plus named extras, manifest-driven and extensible
  without an app update. Paste an unknown endpoint, infer its dialect, discover its
  models. Import a config from OmniRoute, 9Router, LiteLLM, one-api or CLIProxyAPI.
- **Routing** — 19 composable strategies, automatic failover on timeout/`401`/`429`/`5xx`,
  and quota-aware key rotation *across* providers, so one exhausted key switches to
  another instead of failing. Conversation affinity keeps provider-side prompt caches
  alive across model switches.
- **Phone-aware** — battery floor, thermal ceiling, metered-connection policy,
  offline-first with queued cloud work, llama.cpp in Termux. No server-side gateway
  can make these calls, because only a phone knows them.
- **Operations** — self-updating with signature verification and rollback, MCP
  federation over the servers your agents already use, prompt-injection screening,
  a bilingual UI (German by default).

Full detail: [`docs/droidroute-spec.md`](docs/droidroute-spec.md) · parity and
differences in [`docs/12-omniroute-parity.md`](docs/12-omniroute-parity.md) and
[`docs/13-competitive-landscape.md`](docs/13-competitive-landscape.md).

## Look and feel

The interface is specified, not improvised — [`docs/14-design-system.md`](docs/14-design-system.md).

A **working instrument panel at night**: dark bakelite, engraved hairline labels,
brass terminals, real signal-lamp colours. Depth comes from **borders only**. No
glass, no glow, no gradient hero, no frosted panel — those are the visual shorthand
of every generated dashboard, and this one is trying not to be one.

Its signature element is the **Signalweg**, drawn above: the client line, the
DroidRoute switch, the provider lines, and a lamp per endpoint whose colour is the
real health state. On failure the marker stops *at the hop that failed*. The routing
is the identity; no logo is doing that job.

The header and mark are hand-drawn SVG in the project's own tokens. A hollow lamp
means *unknown*, because the system forbids hiding a gap behind a neutral colour.
They stay exact at any size and diff cleanly in review — a 48 px mark has to.
Photographic and illustrative assets are generated through
[`tools/generate_readme_assets.py`](tools/generate_readme_assets.py), which drives the
global media bridge and refuses to substitute a stock image when a generation fails.

## Quick start

```bash
# 1. Install — build it, or grab the debug APK from the latest build run
./gradlew :app:assembleDebug

# 2. Run it and point your agents at the local endpoint
export ANTHROPIC_BASE_URL=http://127.0.0.1:8787
export OPENAI_BASE_URL=http://127.0.0.1:8787/v1

# 3. Verify
curl http://127.0.0.1:8787/health
```

Provider configuration and the UI arrive with T-016 onward. Right now the server
speaks `/health` and enforces the auth floor.

## This repository builds itself

It is not documentation *about* DroidRoute — it is the build plan, and an agent
executes it. [`plan/`](plan/INDEX.md) holds **208 task files** across 18 phases.
Per task: at least two skills in parallel via subagents, one of which verifies, every
step logged, one commit and one push. Any model can resume from [`status/`](status/PROGRESS.md)
alone, because history is the handover mechanism.

```bash
git clone https://github.com/mertgoevse-wq/droidroute.git droidroute
cd droidroute
bash scripts/bootstrap.sh    # tools, tooling inventory, plan, links, design gate, secrets
```

Then hand a coding agent the code word from [`KICKOFF.md`](KICKOFF.md):

```text
Anlauf-8787
```

It reads the rules, resumes from `status/NEXT.md`, and works the plan. No chat history
needed — everything it needs is in the repository.

| Start here | Purpose |
|---|---|
| [`AGENTS.md`](AGENTS.md) | operating rules for any coding agent (canonical) |
| [`KICKOFF.md`](KICKOFF.md) | the start file — one code word, then it builds the project |
| [`status/PROGRESS.md`](status/PROGRESS.md) | what is done, what is next |
| [`status/TOOLING.md`](status/TOOLING.md) | which skills, plugins and MCP servers are installed |
| [`plan/INDEX.md`](plan/INDEX.md) | all 208 tasks, phases and dependencies |
| [`handbooks/`](handbooks/01-agent-handbook.md) | orchestration, skills, git, logging, anti-slop rules |

## Health checks

```bash
python3 tools/check_plan_consistency.py   # plan, docs and tooling agree
python3 tools/check_links.py              # every cross-reference resolves
python3 tools/check_design_slop.py        # no banned aesthetic
./gradlew :app:testDebugUnitTest          # the test suite
scripts/preflight-secrets.sh              # no keys in the repository
```

## Ground rules

- **No secret ever enters this repository.** A preflight runs before every commit.
- **No placeholders, no invented URLs or model ids, no unrequested scope.**
  See [`handbooks/07-anti-slop-rules.md`](handbooks/07-anti-slop-rules.md).
- **No check is weakened to make a commit pass.** No deleted test, no raised threshold.
- **Every step is logged, committed and pushed**, so work is never trapped in one session.
- **Use the tools that exist** — read the generated inventory
  ([`status/TOOLING.md`](status/TOOLING.md)) before writing a new procedure.

## License

MIT — see [`LICENSE`](LICENSE).

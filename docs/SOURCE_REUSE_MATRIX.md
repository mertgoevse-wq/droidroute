# Source Reuse Matrix

> **Purpose:** Classification of all audited source repositories for DroidRoute. Each source is classified as **KEEP**, **ADAPT**, **REWRITE**, **REFERENCE ONLY**, or **IGNORE** with a concise justification.

---

## Classification Legend

| Code | Meaning |
|------|---------|
| **KEEP** | Take as-is, minimal/no changes |
| **ADAPT** | Core logic reusable, needs integration layer / package rename / API alignment |
| **REWRITE** | Concept valuable, but implementation unsuitable (wrong stack, unmaintainable, license risk) |
| **REFERENCE ONLY** | Study for patterns/algorithms, do not copy code |
| **IGNORE** | Not relevant, abandoned, or superseded |

---

## Primary Candidate: ClauDroide (`/home/mert/claudroide`, `/home/mert/claudroide-first-party/claudroide`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Jetpack Compose UI (Design System, Components, Theme)** | **KEEP** | Mature, accessible, well-tested design tokens (ColorTokens, TypeTokens, Spacing), components (CodeBlock, StreamingText, ToolCard), terminal ANSI parser. Directly usable for DroidRoute chat/code UI. |
| **Chat Engine (ChatScreen, ChatViewModel, ConversationManager, MessageComposerEngine, StreamingResponseTest)** | **ADAPT** | Solid streaming + Markdown + code block rendering. Needs provider-agnostic message model (currently Anthropic/OpenAI coupled). |
| **Persistence (Room DAOs, SessionDataStore, SessionResumptionManager)** | **ADAPT** | Schema usable; DAO patterns transferable. DroidRoute needs different entity set (providers, models, keys, quotas, skills, MCP). |
| **Provider System (ProviderCatalog, ProviderConfigManager, ModelSelectionManager, AnthropicMessageFormat, OpenAiMessageFormat, ProviderTransport, StreamProtocol)** | **ADAPT** | Good abstraction bones. Must be extended for BYOK, custom endpoints, local models, OmniRoute parity. |
| **Model Routing / Fallback (ModelFallbackPolicy, ModelCapabilityRegistry, CostEstimator)** | **ADAPT** | Core routing logic reusable; needs quota-aware rotation, health checks, local-model fallback. |
| **Execution Backend / Runtime (Linux backends: PRoot, AVF, QEMU, Native, Remote — in `feature/linux/`)** | **KEEP** | **High-value.** Complete multi-backend Linux runtime (PRoot, AVF/QEMU, native). Terminal/PTY, VNC/RFB, distro provisioning, bootstrap. Directly usable for DroidRoute "Terminal + Linux" workbench. |
| **PTY / Terminal (TerminalSession, TerminalTransport, SocketPtyTransport, TerminalBuffer, TerminalKeys)** | **KEEP** | Battle-tested PTY over socket. Needed for DroidRoute terminal panel. |
| **SAF / USB / Project Access (UsbProjectAccess, PersistentFolderAccess, ZipProjectImportPolicy, DocumentFileWorkspace)** | **KEEP** | Storage Access Framework + USB mass storage handling. Essential for "Projects on USB/SSD" requirement. |
| **Git (GitCloneLoader, GitMergeConflict, GitProviderAuth, GitSecretScan, GitPushApproval)** | **KEEP** | Full Git workflow (clone, diff, conflict, push approval, secret scan). Reusable for DroidRoute code workspace. |
| **Diff / Patch (DiffGenerator, WorkspacePatchApplier, FilePatch entity)** | **KEEP** | Unified diff generation + application. Core for "Code → Diff → Apply" loop. |
| **Skills (SkillDiscoveryInventory, SkillGlobalInstall, SkillCompatibility, SkillInstallApproval, SkillSupplyChainReview)** | **ADAPT** | Registry + install + approval flow exists. DroidRoute needs MCP bridge + on-demand loading (see design-skill-library). |
| **MCP (McpToolConnection, McpToolConnectionRegistry, McpPermissionView, ToolApprovalModel, ToolRightModel, AndroidMcpBridge)** | **ADAPT** | Connection + permission model good. Needs stdio/HTTP transport unification, dynamic tool discovery. |
| **Agent Dispatcher (AgentToolLoop, AgentTaskPlanner, AgentContextManager, AgentConcurrencyLimiter, SubagentRoster, SubagentRunReport)** | **ADAPT** | Multi-subagent orchestration with planning, context budget, concurrency limit, retry policy. Core for "Claude-Code-like agent". |
| **Security / Permissions (PermissionCenter, PermissionManager, CommandRiskScanner, DangerousCommandPolicy, ApprovalHistory, DeviceProtectionPolicy)** | **KEEP** | Comprehensive capability/approval system. Audit log, risk scanner, command preview. Essential for DroidRoute agent safety. |
| **Foreground Service / Background (BackgroundTaskManager, Linux server supervisors)** | **ADAPT** | Service lifecycle exists. DroidRoute needs wakeword/assistant foreground service — different entry point. |
| **Hardware / A56-specific (CapabilityDetector, DeviceCapabilityReport, ThermalAndChargeProfile)** | **REFERENCE ONLY** | Probing logic useful; DroidRoute will re-implement with own capability registry. |
| **Autonomous Build Loop (RootfsBuildPipeline, RuntimeBootstrapEngine, etc.)** | **IGNORE** | Distro build pipeline — not needed for DroidRoute (we ship APK, not rootfs). |
| **TV / Desktop / Remote Desktop Viewer** | **IGNORE** | Out of scope for mobile-first DroidRoute. |

---

## PocketCodeAgent (`/home/mert/claudroide-first-party/PocketCodeAgent`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Workbench UI Layout (MainShellScreen, AppTab, CodeEditorPanel, DiffPanel, FileTreePanel, PreviewPanel, TerminalPanel)** | **REFERENCE ONLY** | Excellent split-pane workbench pattern (Chat \| Code \| Files \| Terminal \| Preview). Do not copy Compose code — DroidRoute will build own adaptive navigation (Drawer/Rail/Bottom). |
| **Provider Setup / Model Bar (ProviderSetupScreen, ProviderViewModel, ProviderPreset)** | **ADAPT** | Clean provider onboarding flow. Reusable as "Add Provider" wizard. |
| **Workspace / File Tree (DocumentFileWorkspace, WorkspaceManager, WorkspaceFile, WorkspacePathHelper)** | **ADAPT** | SAF-based workspace model. Good for "Projects" tab. |
| **Diff / Patch (DiffGenerator, FilePatch entity, WorkspacePatchApplier)** | **KEEP** | Same diff engine as ClauDroide (likely shared origin). Keep one canonical copy. |
| **Terminal (TerminalCommand entity, TerminalCommandDao)** | **REFERENCE ONLY** | Simpler than ClauDroide's PTY; reference for command history model. |
| **Agent Actions / Registry (AgentAction, AgentActionParser, AgentRegistry, AgentRolePromptBuilder)** | **REFERENCE ONLY** | Action schema + parser patterns. DroidRoute agent uses different tool set. |
| **Context Budget / Sanitizer (ContextBudget, ContextSanitizer, FileRelevanceScorer, WorkspaceContextBuilder)** | **ADAPT** | Token budget + relevance scoring directly applicable to DroidRoute agent context management. |
| **MCP (McpServerConfig, McpConnectorRepository, McpTool, McpPermissionPolicy)** | **ADAPT** | Config-driven MCP server registry. Complementary to ClauDroide's connection-centric model. |
| **Skills (Skill, SkillRegistry, SkillPromptBuilder)** | **ADAPT** | Lightweight skill model. Merge with ClauDroide's richer install/approval flow. |
| **Security (EmergencyStopState, OwnerAuthState, OwnerSecurityManager, SensitiveAction)** | **REFERENCE ONLY** | Emergency stop + owner auth patterns. DroidRoute has own Keystore-based KeyVault. |

---

## ClawScreen (`/home/mert/clawscreen`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Screen Capture (MediaProjection)** | **REFERENCE ONLY** | Spec documents MediaProjection + AccessibilityService approach. No Kotlin source found (spec-only repo). |
| **Accessibility Service (ClaudroideAccessibilityService in ClauDroide)** | **ADAPT** | ClauDroide has the actual service implementation. Use that. |
| **Touch / Swipe / Text Input / ADB** | **REFERENCE ONLY** | Spec describes semantics. Implementation will be in DroidRoute's `device` module. |
| **App-Specific Adapters (Cubasis, FL Studio, Music App Control)** | **REFERENCE ONLY** | Valuable domain knowledge for Phase 13. No code to copy. |
| **Screen Verification (ActionVerification, ScreenDiff, ScreenTreeParser)** | **ADAPT** | "Act → Screenshot → Verify" pattern. Core for DroidRoute Screen Agent. |

---

## lokicode (`/home/mert/claudroide-first-party/lokicode`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Architecture Docs (ARCHITECTURE.md, CAPABILITIES.md, DECISIONS.md, PROJECT_STATE.md)** | **REFERENCE ONLY** | Excellent documentation of local-first, offline-capable, zero-trust architecture. Read for principles. |
| **Assistant / Studio / Terminal / Autonomy / Router / Health-Model / Orchestrator** | **REFERENCE ONLY** | Conceptual alignment with DroidRoute goals. No Kotlin/Android code to reuse (appears to be Python/TypeScript project). |
| **Local-First / Offline / Zero-Trust / Sandbox Concepts** | **REFERENCE ONLY** | Design principles only. |

---

## mobile-linux-lab (`/home/mert/claudroide-first-party/mobile-linux-lab`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Linux Backends (PRoot, AVF, QEMU, Native, Remote)** | **KEEP** | **Same codebase as ClauDroide** (shared `mll-001` module). Single source of truth. |
| **Terminal / PTY / VNC / RFB** | **KEEP** | Same as above. |
| **Distro Provisioning (DistroCatalog, DistroDownloader, RootfsBuilder, TarArchiver/Extractor, PackageManager)** | **IGNORE** | Not needed for DroidRoute APK. |
| **Recovery / Backup / Partition / Safety Gates** | **IGNORE** | Device-recovery tooling, out of scope. |
| **SSH / Remote / Tunnel** | **REFERENCE ONLY** | Patterns for remote Linux access. DroidRoute may offer "remote backend" later. |
| **UI (Compose screens, DesignTokens)** | **REFERENCE ONLY** | Simpler UI; ClauDroide's design system is richer. |

---

## design-skill-library (`/home/mert/claudroide-first-party/design-skill-library`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Skill Discovery / On-Demand Loading (select-skills.py, build-index.py, skills/ directory)** | **ADAPT** | Python-based CLI skill selector + registry. DroidRoute needs Kotlin/Android equivalent: runtime skill loader, `/design` command, anti-slop gate. |
| **Anti-Slop Gate (slop-scan.sh)** | **ADAPT** | Lint-like quality gate. Port to Gradle task / CI check. |
| **Curation TSVs (CURATION.tsv, CURATION2.tsv, CURATION3.tsv)** | **REFERENCE ONLY** | Curated skill metadata. Use as seed data for DroidRoute skill registry. |
| **Commands (`/design`, install.sh, migrate-existing.sh)** | **REFERENCE ONLY** | UX patterns for skill management. |

---

## claude-media-bridge (`/home/mert/claude-media-bridge/claude-media-bridge`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **MCP Server (TypeScript, stdio transport)** | **ADAPT** | Bridges to Google (Nano Banana), OpenAI (DALL-E 3), Stability (SD3.5), Fal.ai (FLUX), Pollinations. DroidRoute needs **Kotlin** client calling this MCP, or embed equivalent logic. |
| **Image Generation (generate_image, providers: google, openai, stability, fal, pollinations)** | **KEEP (via MCP)** | Keep as external MCP server. DroidRoute calls it via MCP protocol. |
| **Music Generation (Lyria), Video Generation (Veo)** | **REFERENCE ONLY** | Capability stubs. DroidRoute media pipeline will call MCP when available. |
| **Android Gallery Sync / Media Scanner** | **ADAPT** | Output → `/sdcard/Pictures` + `MediaScannerConnection`. Reusable for DroidRoute media save flow. |
| **Model Discovery (check_media_capabilities)** | **KEEP (via MCP)** | Runtime capability query. DroidRoute will call this to populate "Models → Media" UI. |

---

## AirBeat Studio (`/home/mert/claudroide-first-party/airbeat-studio`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Audio / MIDI / OSC / DAW Integration** | **REFERENCE ONLY** | TypeScript/React codebase. Domain knowledge for Phase 13 (Cubasis/FL Studio control). No Android code to reuse. |
| **Motion / Controller** | **REFERENCE ONLY** | Hardware integration patterns. |

---

## Genesis Harness (`/home/mert/claudroide-first-party/Genesis_Harness`)

| Component | Classification | Justification |
|-----------|----------------|---------------|
| **Provider Abstraction / Memory / Orchestrator / Self-Improvement** | **REFERENCE ONLY** | Python-based agent framework. Architectural patterns only (multi-provider router, memory, self-improvement loop). |
| **Offline Fallback** | **REFERENCE ONLY** | Principle: graceful degradation when cloud unavailable. |

---

## Other Repositories (Brief)

| Repository | Classification | Notes |
|------------|----------------|-------|
| `claude-code-android` (GitHub) | **REFERENCE ONLY** | Unofficial Claude Code port. Study for "real engine on phone" patterns. |
| `bolt-diy-android` | **IGNORE** | Bolt.new clone, not relevant. |
| `aster-code` | **IGNORE** | No Kotlin/Android code found. |
| `veldra-video-analysis`, `veldra-music-intelligence` | **IGNORE** | Media analysis, not mobile app. |
| `awesome-prompts`, `awesome-prompts-full` | **REFERENCE ONLY** | Prompt templates. Use selectively via `docs/PROMPT_SOURCES.md`. |
| `flylab`, `perpybridge`, `exy`, `freebuffclaw-bridge`, `Linear` | **IGNORE** | Unrelated / experimental. |

---

## Summary: What DroidRoute Actually Builds vs. Reuses

| DroidRoute Module | Primary Source | Action |
|-------------------|----------------|--------|
| **UI / Design System** | ClauDroide | **KEEP** (design tokens, components, theme) |
| **Chat + Streaming** | ClauDroide + PocketCodeAgent | **ADAPT** (provider-agnostic message model) |
| **Projects / Workspace / Files** | PocketCodeAgent + ClauDroide (SAF) | **ADAPT** (merge SAF workspace + file tree) |
| **Code Editor / Diff / Preview** | PocketCodeAgent (UI pattern) + ClauDroide (diff engine) | **ADAPT** (new Compose editor, keep diff engine) |
| **Terminal / PTY / Linux** | ClauDroide / mobile-linux-lab (shared `mll-001`) | **KEEP** (entire backend + PTY + VNC) |
| **Agent Runtime (Planning, Tools, Subagents, Context, Verification)** | ClauDroide | **ADAPT** (extend for DroidRoute tool set) |
| **Provider / Model Registry / Router / Fallback** | ClauDroide + PocketCodeAgent | **ADAPT** (unify, add BYOK, local models, OmniRoute parity) |
| **Local Models (Runtime Abstraction CPU/GPU/NPU)** | **REWRITE** (new) | No existing implementation. Hardware probe from ClauDroide `CapabilityDetector` as reference. |
| **Skills / MCP Platform** | ClauDroide (MCP) + design-skill-library (discovery) + PocketCodeAgent (skill model) | **ADAPT** (merge three approaches) |
| **Media (Image/Audio/Video)** | claude-media-bridge (MCP) | **KEEP via MCP** (call external bridge) |
| **Device Assistant (Wakeword, Accessibility, Screen Agent)** | ClauDroide (AccessibilityService) + ClawScreen (spec) | **REWRITE** (new Android service + semantics layer) |
| **Security / KeyVault / Audit Log** | ClauDroide (PermissionCenter, Keystore) + DroidRoute existing (KeyVault, Redactor) | **KEEP + ADAPT** (DroidRoute already has KeyVault; merge ClauDroide approval system) |

---

## License Notes (Preliminary)

All listed repositories are **own repositories** (GitHub user `mertgoevse-wq` or local). No third-party code copied without license check.

- ClauDroide, PocketCodeAgent, ClawScreen, mobile-linux-lab, design-skill-library, claude-media-bridge, lokicode, Genesis_Harness, airbeat-studio — all authored by the same owner.
- **No license compatibility issues** for internal reuse.
- External dependencies (Room, Ktor, Compose, OkHttp, Kotlinx, Conscrypt, Robolectric, etc.) are Apache-2.0 / MIT / BSD compatible.

> **Action:** Document each adopted component in `docs/PROVENANCE.md` with exact source path, license, and attribution.
# Handover

**Stand:** Task T-016 abgeschlossen, nächster Task T-017 (Request-Logging-Middleware). Kette läuft, keine offenen Stop-Gründe.

## Was gerade gilt

- Skills für Claude Code und Freebuff sind global installiert (`~/.agents/skills`, für Claude Code symlinkt nach `~/.claude/skills`). Projekt-Skills liegen in `.claude/skills/`, Freebuff sieht sie über `.agents/skills` (Symlink).
- Slash-Befehle in `.claude/commands/`: `/task`, `/verify`, `/provider`, `/routing`, `/ui`, `/scout`, `/security-check`.
- Tooling-Inventur ist frisch (`status/TOOLING.md`, 80 globale Skills, 48 Plugins, 4 MCP-Server).

## Offen

- 4 Robolectric-DAO-Tests sind auf diesem ARM64-Host nicht ausführbar (`status/ERRORS.md`, accepted-risk). Sie laufen in CI.
- Fehlende Werkzeuge, auf die Skills verweisen: `tools/check_providers.py` (T-036 liefert ihn), `tools/handover_bundle.py`. Bis dahin nicht als bestanden werten.
- Offene Owner-Fragen aus `README-spec.md` §9 sind vor Phase 03 fällig.

## Nächster Schritt

`/task T-017` oder „Anlauf-8787“ (siehe `KICKOFF.md`).

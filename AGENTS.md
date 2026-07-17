# AGENTS.md

StreamBox is developed agentically against the docs in `/docs`.

## Mandatory order

1. Read `docs/PRD.md` + `docs/ARCHITECTURE.md`
2. Check current focus in `docs/ROADMAP.md`
3. Implement only the requested ROADMAP item
4. Mark completed checkboxes in `docs/ROADMAP.md`

## Hard constraints

- No EPG, VOD/series, backend, or cloud sync unless ROADMAP opens it
- Package: `com.alicious.streambox`
- Single branch (`main`), fast iteration
- EN primary, TR secondary
- Never log XTREAM passwords

## Design

Functional UI can ship before Figma. Visual polish follows `docs/DESIGN_BRIEF.md` / Figma export in Phase 4.

**Figma Make (locked):** https://www.figma.com/make/IqMgKNDuIay0T8LX4glORp/Mobile-UI-Kit-for-StreamBox  
Tokens: `docs/DESIGN_TOKENS.md`

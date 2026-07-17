# StreamBox — Figma Make Design Brief

Paste this entire brief into Figma Make. Generate a **mobile app UI kit + key screens** for Android & iOS (single design system).

---

## Product

**StreamBox** — custom IPTV / M3U playlist player.  
Users paste their own M3U URL or XTREAM credentials. The app lists channels and plays streams. No content is hosted by the app.

**Tagline:** Your playlists. Your player.

## Visual direction

- **Dark streaming** aesthetic (prestige TV / modern player app)
- Not purple-gradient AI defaults; not cream/serif editorial
- Atmosphere: deep charcoal / near-black surfaces, subtle layered gradients, soft depth
- Accent: one confident accent (electric teal or amber-gold — pick one and stay consistent)
- Typography: expressive but readable; strong title face + clean UI sans (avoid Inter/Roboto defaults if Make allows alternatives)
- Motion-ready layout: clear hierarchy for later micro-interactions (list appear, player controls fade)

## Brand

- App name **StreamBox** must be hero-level on onboarding / splash — not only nav text
- No content artwork required; use abstract dark gradient planes + subtle waveform / signal motif if needed
- Avoid IPTV pirate clichés (skulls, “free TV”, satellite dishes overload)

## Screens to generate (in order)

1. **Splash / Brand** — StreamBox wordmark dominant
2. **Onboarding** — one headline, one sentence, primary CTA “Add playlist”, secondary “I have XTREAM”
3. **Home (empty)** — brand-aware empty state + Add CTA
4. **Home (populated)** — list of playlists (name, type badge M3U/XTREAM, channel count)
5. **Add Source** — segmented control: M3U | XTREAM; forms for each
6. **Channels** — search field, horizontal category chips, vertical channel rows (logo, name, favorite)
7. **Player** — fullscreen dark player chrome; minimal controls; channel title; back
8. **Favorites** — same row style as channels
9. **Settings (light)** — language, privacy link, version (keep minimal)

## Layout rules

- First viewport = one composition, not a dashboard
- No cards in hero/onboarding
- Cards only where they aid interaction (playlist row, form container if needed)
- One job per screen
- Comfortable thumb reach for primary CTAs
- Design for ~390×844 and note Android denser variant if Make supports variants

## Components to include

- Primary / secondary buttons
- Text fields (URL, username, password)
- Playlist list item
- Channel list item (incl. favorite icon states)
- Category chip (selected/unselected)
- Top app bar / back
- Empty state block
- Error banner / inline error
- Player control cluster

## Copy (EN)

- Onboarding headline: `Your playlists. Your player.`
- Supporting: `Import M3U or XTREAM and watch with a fast, modern player. You provide the source — we just play it.`
- CTA: `Add playlist`
- Disclaimer (small): `StreamBox does not host or provide media content.`

Also provide TR variants for the same strings in a text annotation.

## Deliverables needed from Make

1. Mobile screens above
2. Color styles / variables (bg, surface, accent, text primary/secondary, danger)
3. Type styles (display, title, body, caption)
4. Component set for list rows + buttons + fields
5. Export-ready frames for store screenshot composition (optional but useful)

## Out of scope for design

EPG grids, VOD catalogs, social feeds, multi-column tablets (phone-first only for v1).

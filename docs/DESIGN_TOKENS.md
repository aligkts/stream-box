# StreamBox — Design Tokens (from Figma Make)

**Source:** https://www.figma.com/make/IqMgKNDuIay0T8LX4glORp/Mobile-UI-Kit-for-StreamBox  
**Fonts:** Barlow Condensed (display) · DM Sans (UI)

## Colors

| Token | Hex / value | Use |
|-------|-------------|-----|
| `bg` | `#0B0C0E` | App background |
| `bg2` | `#0F1012` | Alt ground |
| `surface` | `#151719` | Elevated surface |
| `surface2` | `#1C1F23` | Inputs / secondary |
| `surface3` | `#242729` | Chips / muted fill |
| `surface4` | `#2C3035` | Toggle track |
| `line` | `rgba(255,255,255,0.06)` | Hairline |
| `line2` | `rgba(255,255,255,0.11)` | Input border |
| `teal` | `#00CEC2` | Primary accent (only) |
| `tealDim` | `rgba(0,206,194,0.12)` | Soft fill |
| `tealDim2` | `rgba(0,206,194,0.20)` | Ghost border |
| `tealGlow` | `rgba(0,206,194,0.28)` | Primary button shadow |
| `text` | `#ECEEF2` | Primary text |
| `sub` | `#97A0AB` | Secondary text |
| `muted` | `#62686F` | Labels / captions |
| `faint` | `#3A3F45` | Disabled / faint |
| `red` | `#E04B4B` | Error / danger |
| `amber` | `#D97706` | Warning |

## Type

| Role | Font | Weight | Size |
|------|------|--------|------|
| Display / brand | Barlow Condensed | 700–800 | large |
| Screen title | DM Sans | 600 | 17px |
| List item | DM Sans | 500 | 15px |
| Body | DM Sans | 400 | 14px |
| Secondary | DM Sans | 400 | 12px |
| Label (caps) | DM Sans | 600 | 11px · tracked |

## Radius

- Buttons: ~16px (`rounded-2xl`)
- Fields / chips: ~12px (`rounded-xl`)
- Theme CSS radius: `0.75rem`

## Screens in Make kit

1. Splash  
2. Onboarding  
3. Home empty  
4. Home filled (playlists)  
5. Add Source (M3U \| XTREAM)  
6. Channels  
7. Player  
8. Favorites  
9. Settings  
+ Component palette + bottom nav (Home / Favorites / Settings)

## Motif

Waveform bar logo (9 bars) in teal — brand mark next to “StreamBox”.

## Implementation note

Treat Make React/Tailwind as **reference only**. Port tokens + layout intent into Compose Multiplatform (`Theme.kt` + screens). Do not paste React.

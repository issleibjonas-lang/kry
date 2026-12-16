# Kryptonian Powers (Recreation) - NeoForge 1.21.1

Independently written mod, no code or assets from any other mod.

Get powers: craft or take the **Kryptonian DNA Syringe** (Creative: Tools tab) and right-click.
Recipe: iron ingot, glass, nether star (diagonal). Replace via datapack if you like.

| Key | Power |
|---|---|
| R (hold) | Heat vision |
| G (hold) | Frost breath |
| V | Thunderclap |
| B (hold, release) | Charged super punch (craters when fully charged) |
| H | Grab entity / throw |
| J | Toggle flight |
| ] / [ | Flight speed (top 2 levels = sonic, breaks blocks) |
| X | X-ray vision (client-side entity outlines) |
| Y | Solar Pulse (ultimate) |
| N | Absolute Dive (ultimate, while airborne) |

All keys are rebindable. Powers are kept on death and no fall damage.

## Build
- Local: JDK 21, then `./gradlew build` (jar in `build/libs/`).
- No setup: push to GitHub; the Actions "Build" workflow uploads the jar as artifact `kryptonpowers-jar`.

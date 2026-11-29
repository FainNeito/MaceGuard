# Four Warzone kits

## Specification

- Fresh configurations expose SMP, Cart, Mace and Spear Mace as explicit scheduled kits.
- SMP and Cart include the cobweb effect; Mace and Spear Mace do not. All four impose no MaceGuard wind-charge or pearl cooldown.
- SMP and Cart disable maces and spears for sword-and-shield combat; Cart adds TNT carts. Mace permits spears but disables Lunge; Spear Mace permits both. This is a working interpretation of the discussion, pending user feedback.
- Keep Minecraft's native ender-pearl cooldown unless the user requests otherwise. Preserve the ability to configure existing custom restrictions; do not silently rewrite installed server configuration.
- Preserve existing combat carryover and region boundaries; allow server operators to choose the cycle timing.

## Evidence and tasks

- Base: fork main d87b5390e87b1e505b71dcddf7c303ac077a9464. Roundtable loopback unavailable; isolated source work only.
- Default prior SMP kit has a five-second pearl and wind-charge cooldown. Schedule mixes fixed and random selections.
- Prove: validate the bundled schema and composed effects/restrictions for all four kits, schedule order, and disabled default pearl cooldown modifiers. Run the existing relevant and full Maven tests.
- Refine: review existing installations and config migration; make a reviewable PR only after checks. Do not deploy or restart production.
- Project-local EARS validator/state helper discovery remains pending. Record results here. GUI kit choices change; an interactive preview and mobile-accessible link remain required for delivery.

## Verification 2026-11-29

- User confirmed ordinary Mace permits spears with Lunge disabled, and Minecraft's native pearl cooldown stays.
- Full offline Java 21 Maven verify: 678 tests, zero failures/errors/skips; bundled schema validated and four exact sets are tested. Two legacy migration/transition failures found on first full run were resolved by retaining the disabled legacy spear kit and testing custom pearl cooldown cleanup explicitly.
- Schema 7 migration deliberately preserves existing server kits and schedule; this default config does not update an installed server. Existing live configuration and production binaries have not been checked or changed.
- No project-local EARS validator or SPEAR state helper found. Manual requirements and evidence recorded here. Roundtable 127.0.0.1:8080 unavailable; no shared TEST/client or production use.
- preview/four-warzone-kits.html is a simulation. Four buttons and detail content were exercised in a Node DOM stub; browser rendering and touch behavior were not verified because the in-app browser was unavailable. No mobile-accessible hosted preview link is available.
- Source is unmerged. MaceGuard.jar is a local test build; no artifact is approved for production. Repository may be embedded in a monorepo; its current pin and combined build require separate verification after merge.


- 2026-11-29: User requested cobwebs disabled in Mace and Spear Mace; existing installations still need a deliberate configuration update.
- Updated preset verification: Java 21 offline Maven verify passed all 678 tests; native client acceptance remains outstanding.

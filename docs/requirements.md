# Warzone combat and batch modifier requirements

- **MG-WZ-WATER-SOURCE-01:** When a player successfully breaks a tracked Warzone cobweb that replaced a water source, the source shall remain consumed. Failed placement recovery, ordinary expiry, flowing-water restoration, non-Warzone policies and water washing away webs retain their existing behavior.

This SPEAR slice covers the cumulative Warzone changes and the PR authorized on 2026-10-04. `docs/WARZONE.md` remains the broader gameplay reference. This PR task authorizes production inspection only.

## EARS requirements

- **MG-WZ-11B:** When a player in the named Cart kit with CARTS enabled uses Flint and Steel to light ordinary air, the final WorldGuard fire placement may proceed only when player, support and destination are all in the effective Warzone alone. Any other kit, overlay, explicit block policy, veto, non-flint item, multi-block placement or unresolved scope shall receive no additional permission.
- **MG-WZ-11C:** When MaceGuard grants that specific Cart flame, the original air cell and ownership shall be recorded durably before accepting it. The flame shall expire on the first maintenance pass at or after 30 seconds, and be retired sooner on Cart exit, accepted reload or restart. No more than 64 granted flames may be active; if ownership cannot be recorded, the placement shall fail closed. Existing map fire, replacement blocks, other fire sources and other temporary-block types shall not be cleaned up as Cart fire. Unavailable chunks shall defer cleanup without loading a chunk just to extinguish a flame.

- **MG-WZ-01:** When an authorized player opens modifier management without an ID, the GUI shall let them select and deselect multiple enabled modifiers across pages before applying an override.
- **MG-WZ-02:** While the draft is being edited, the live modifier set shall remain unchanged. Before applying, the GUI shall display additions and removals, validate conflicts and count limits, require the existing permission and kit-detachment checks, and require a duration choice.
- **MG-WZ-03:** When CombatLogX tags a player inside an effective `warzonerotator-combat-zone: allow` region, MaceGuard shall latch Warzone combat until CombatLogX untag, death, quit, dependency loss, or runtime replacement. A CombatLogX or MaceGuard bypass shall not receive restrictions or a bar.
- **MG-WZ-04:** While Warzone combat is latched, the optional boss bar shall use CombatLogX's remaining and maximum timer values, a red vanilla fill, and `#EE4B00` title text by default. It shall disappear when the latch ends. The red fill, title, text color, and visibility shall be configurable.
- **MG-WZ-04A:** Before showing the Warzone combat bar, MaceGuard shall suppress that player's CombatLogX Boss Bar expansion display without permanently changing the player's preference. When Warzone combat ends, MaceGuard shall hide its bar before restoring CombatLogX's display. If suppression cannot be confirmed, MaceGuard shall not show its bar. Players shall never have both combat bars shown by the two plugins at once.
- **MG-WZ-05:** During ordinary combat without a Warzone latch, MaceGuard shall allow Elytra starts and boosts, Riptide, and non-pearl teleports. When a Warzone latch exists, the configured Warzone movement and teleport restrictions shall apply inside the Warzone and, when carryover is enabled, after exit until CombatLogX untag. Ender Pearl stasis remains a separate decision.
- **MG-WZ-06:** Existing schema-7 operator files without the new `combat.warzone-tag` section shall load with safe defaults. Invalid bar colors or unknown keys shall be rejected without replacing the active runtime.
- **MG-WZ-07:** While a player has a Warzone combat latch, entering configured WorldGuard regions `spawn` or `market` shall be cancelled for walking and teleportation, including Ender Pearls and after leaving the Warzone. Players already inside a blocked region may move within or leave it. Bypassed and ordinary CombatLogX-tagged players shall not be blocked. Region IDs shall be configurable and checked by `/warzone validate`.
- **MG-WZ-09:** A successful player hit and a launched Ender Pearl shall refresh an existing Warzone combat latch to CombatLogX's full configured duration. CombatLogX remains the timer authority. Cancelled damage, cancelled pearl launches, bypassed players, and players outside Warzone combat shall not receive a MaceGuard retag. If CombatLogX has already refreshed the tag, MaceGuard shall avoid a duplicate refresh.
- **MG-WZ-08:** A valid NotBounties player kill during Warzone combat shall remain eligible for its normal bounty claim and reward. MaceGuard shall not cancel the kill or NotBounties claim event. The Warzone WorldGuard region shall allow NotBounties' `claim-bounties` flag; the existing NotBounties anti-abuse and world rules still apply.

## Boundaries

- **MG-REVIEW-01:** Review cleanup shall preserve current combat timer, boss-bar handoff/rollback, Warzone geometry, item-denial, and GUI permission behavior. Each reported issue shall be fixed or documented with its precise disposition; no quality rules shall be disabled to pass checks.

- **MG-WZ-13:** When a Warzone combat-tagged player successfully launches a wind charge inside the effective Warzone and wind charges are enabled, MaceGuard shall refresh the existing CombatLogX timer. Disabled attempts shall not refresh combat. Outside the effective Warzone, a successful player wind-charge launch shall refresh existing ordinary CombatLogX combat, including carried Warzone tags. Untagged/bypassed players, dispensers, other projectiles, and cancelled launches shall not trigger a refresh. Deferred work shall respect expiry, disconnect and runtime replacement; duplicate refreshes shall be avoided.

- **MG-WZ-12:** When an eligible main-hand Lunge Jab passes the active Spear and Lunge restrictions, MaceGuard shall refresh an existing Warzone combat tag inside the effective Warzone, or an existing ordinary CombatLogX tag outside it. It shall use CombatLogX's configured duration without starting combat or creating a Warzone latch. Denied, suppressed, unenchanted, unready, off-hand, and cancelled actions shall not refresh combat. Deferred refreshes shall recheck combat, bypass, connection, and runtime lifetime.
- **MG-WZ-12A:** Where Paper supplies EntityLungeEvent, MaceGuard shall recognize the native Lunge attempt without requiring a separate arm-swing packet or re-reading attack charge after the Jab. Only a finalized, uncancelled, positive-power player Lunge shall enter the accepted-Jab path. The arm-swing fallback shall remain available on older supported Paper and shall not run alongside the native path.

- **MG-WZ-WATER-CLEAR:** When the active Warzone rules stop allowing cobwebs, MaceGuard shall remove water sources admitted through the cobweb modifier. Cleanup shall preserve untracked sources and resume for unloaded chunks and across restarts.
- **MG-WZ-10:** While COBWEBS is active, a water-bucket right-click shall pass the initial WorldGuard placement delegate as well as the bucket delegates, only for replaceable destinations inside the effective Warzone with no explicit policy veto. Lava, waterlogging/map modifications, excluded regions, and item-use denials remain protected.
- **MG-WZ-11:** While CARTS is active, flint-and-steel item use shall honor Bukkit's separate item-use result. A predicted block-use denial alone shall not reject an otherwise permitted item action; an item-use denial shall never be reopened.

Vanilla clients accept only preset boss-bar fill colors; `#EE4B00` is the title color. CombatLogX Cheat Prevention must be configured separately to stop globally blocking Elytra, Riptide, and teleports. A local build does not establish live Paper/Leaf, WorldGuard, CombatLogX, or client behavior.

- **MG-WZ-14:** While a player already has an active non-bypassed CombatLogX tag, refresh that existing tag while the player is gliding, and after an uncancelled Riptide launch or chorus-fruit teleport. Denied actions shall not refresh; no action shall create combat for an untagged player. Deferred actions shall recheck combat and runtime lifetime. Existing Warzone movement restrictions remain authoritative.

- **MG-WZ-15:** When the Warzone cobweb modifier and effective region flag permit placement, a cobweb may replace water inside the effective Warzone; its original water block data must remain tracked for restoration. Explicit named block policies, denied item use, other regions, and disabled modifiers remain authoritative.
- **MG-WZ-16:** Denying a restricted held item must not itself cancel an otherwise independently permitted block interaction; other plugins and WorldGuard retain their own decisions.

- **MG-WZ-17:** WHEN an uncancelled water flow actually replaces a tracked Warzone cobweb, THE SYSTEM SHALL retire that exact stale tracking record without restoring over the changed block, allowing a later placement at that coordinate. Cancelled flows, webs still present, non-Warzone records, replacement records, and recovery failures shall remain protected.

- **MG-WZ-MACE-SPEARS:** While the bundled Mace kit is active, the existing whole-spear denial shall block spear damage at any reach and suppress Spear Lunge. The bundled Spear Mace kit retains spear use. Existing stock Lunge-only Mace kits shall pick up the whole-spear rule when that modifier is enabled and available.

- **MG-WZ-WATER-LIFETIME:** When a player creates a tracked water source through COBWEBS, MaceGuard shall expire it independently of the rotation. The lifetime defaults to `cobwebs.clear-after` and can be overridden by `cobwebs.water-clear-after`. Map water remains outside this cleanup.

## MG-CART-COVER

- **01:** While the enabled, named Cart kit with CARTS is active, an ordinary Survival player shall be able to spend one stone to cover an AIR cell in the reviewed Warzone interior. No other kit or custom modifier set shall inherit this exception.
- **02:** A player's UUID shall own at most four outstanding placements. A rejected attempt shall not spend or refund an item. Any eligible opponent may mine tracked cover, without drops or experience. Map stone is never a grant target.
- **03:** Cover shall expire after 30 seconds or clear when Cart ends. Restart, storage failure, unloaded worlds/chunks, adjacent attachments, vulnerable ground, pistons and explosions must not leave free resources, permanent structures or writes over changed terrain.

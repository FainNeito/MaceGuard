# Effective Spear status

- Requirement: while the active Warzone rules disable Spears, the hologram and
  `/warzone items` must show Lunge and Spear damage as disabled. Otherwise each
  ability retains its own rule. Inactive scope takes priority.
- Reproduction: on main, the SMP, Cart and Mace kits returned Allowed for the
  two abilities even though the kit disabled Spears. A disabled parent also
  left child cooldowns visible.
- Implementation: read the governing restriction for display only. Reuse it
  in PlaceholderAPI, the command and the menu, preserving the menu explanation.
  Keep the configured modifier map, enforcement, timers and exports unchanged.
- Verification: Java 21 offline clean verify passed 698 tests, including the
  regression cases and all four bundled kits. A local packaged-JAR probe also
  checked the expansion, command and menu formatter for all four kits with
  gameplay active and inactive. This does not verify a rendered client.
- Remaining: check the hologram and item list on an isolated server before
  rollout. This change adds no commands or permissions.

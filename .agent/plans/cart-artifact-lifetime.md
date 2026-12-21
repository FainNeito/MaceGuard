# MG-WZ-CART-LIFETIME

- **Expiry:** When a player places a tracked rail or a TNT minecart under CARTS, it shall expire after `cobwebs.clear-after` from placement, even during an unchanged rotation.
- **Transition:** When the effective round changes, MaceGuard shall restore all owned rail positions and remove all owned TNT minecarts, including when the next round retains CARTS or has identical modifiers. A background schedule change under an override shall preserve artifacts.
- **Ownership:** Cleanup shall preserve map rails, untagged carts, unrelated temporary blocks and replacement terrain. Unloaded artifacts shall be cleaned when loaded without forcing their chunks to load.
- **Proof:** Exercise an active-round expiry, a carts-to-carts rotation before expiry, and map controls with Survival bots on loopback Paper. Use the existing regression, build and compatibility checks. Scope is local isolated verification and source review, with no shared test or production changes.

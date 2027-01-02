# STO Admiralty System Optimizer

A desktop tool that helps a Star Trek Online player pick which of their ships to send on Admiralty assignments. Reference data about ships, assignments and events is shipped as CSV files and refreshed from the project's GitHub repository; each player's own ships are stored locally per Admiral.

## Language

### Reference data

**GameData**:
The read-only reference data the app ships with and refreshes from GitHub: **Ships**, **Renamed Ships**, **Starship Traits**, **Assignment Templates** and **Events**. Loaded once at startup; per-player state does not live here.
_Avoid_: Datastore, ship database (too narrow — it also holds **Assignment Templates** and **Events**), catalogue

**GameData Refresh**:
A background attempt to replace the shipped GameData as one coherent set. A successful refresh becomes active on the next application launch. When a refresh reports failure while the application remains running, it does not expose a partial set; interruption by process or machine termination is outside this guarantee.
_Avoid_: live reload (the refreshed data is not applied to the running application), data update (too generic)

**Ship**:
A ship type as defined by the game, with its faction, tier, rarity, role, Eng/Tac/Sci stats and Special Ability. One entry per ship name in GameData; it carries no per-Admiral Roster or usage state.
_Avoid_: vessel, starship (reserved for Starship Trait)

**Ship Filter**:
The visibility and ordering criteria applied when presenting Ships from GameData, a Roster or usage history. It uses canonical Ship facts and never changes GameData or a Roster.
_Avoid_: Ship Selection (not every filtered view selects), Ship Browser (presentation-specific)

**One-Time Ship**:
A Ship card that can be deployed exactly once and is then consumed, as opposed to a ship the player owns permanently.
_Avoid_: consumable, temporary ship

**Renamed Ship**:
A mapping from a ship's old name to its current name, used to migrate an Admiral's saved ship names when the game renames a ship.
_Avoid_: alias

**Starship Trait**:
The player trait unlocked by mastering a ship; shown alongside the ship so a player can see which traits they own.
_Avoid_: trait (ambiguous with ability), mastery

**Special Ability**:
The bonus text on an Admiralty ship card, parsed into a rule (when it fires and which slots it targets) and a reward (what it changes on the solution).
_Avoid_: bonus, rule (only half of it), reward (only half of it)

### Assignments

**Assignment**:
An Admiralty planning entry with required Eng/Tac/Sci totals, optional **Event** modifiers, a target critical rate, duration, and up to three ship slots.
_Avoid_: mission, task

**Assignment Template**:
A named reference definition in **GameData** with rarity, base Eng/Tac/Sci requirements and duration, used to populate a planning **Assignment**.
_Avoid_: AdmAssignment, mission template, reference assignment

**Event**:
A time-limited modifier to an **Assignment**'s requirements or critical rate.
_Avoid_: modifier

**Solution**:
A scored choice of up to three Roster cards for one Assignment, captured from an Admiral's planning state. A composite Solution covers up to three Assignments without reusing a Roster card; later planning changes make the captured Solution stale for deployment.
_Avoid_: result, plan

### Player

**Roster**:
The Ship cards belonging to one Admiral: each reusable Ship is either Active or in Maintenance, while One-Time Ships are held as quantities. **Ship Usage** is not part of the **Roster**.
_Avoid_: Fleet, inventory, owned Ships

**Ship Usage**:
Historical deployment counts per **Ship**, tracked per **Admiral** and aggregable by faction group or across all **Admirals**. Distinct from a **Roster** and clearable independently of it.
_Avoid_: Statistics, Ship Statistics, usage stats

**Admiral**:
One of the player's characters. Has a **Roster**, **Ship Usage**, and up to three current **Assignment** slots of which one to three actively participate in planning.
_Avoid_: character, player, profile

**Ship Artwork**:
The visual shown on a Ship card, composed from the Ship image, faction background, role frame and rarity frame. When a specific Ship image is unavailable, generic artwork represents the same canonical Ship facts.
_Avoid_: ship icon (too narrow — the composed visual includes more than the Ship image)

**Icon Cache**:
The locally persisted set of composed Ship Artwork, retained so artwork does not need to be acquired and composed again.
_Avoid_: image cache

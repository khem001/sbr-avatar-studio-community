# Parameter-keyed draw order (local authoring)

Reference evidence: official Live2D documentation https://docs.live2d.com/en/cubism-editor-manual/draworder/ and https://docs.live2d.com/en/cubism-editor-manual/drawing-order-group/ describe parameter-keyed paint order and group-local ordering. Specific Mao draw-order tracks and Aka binary were not inspected this batch. No parity claim.

Iki previously sorted parts once on load. Optional per-part orderTrack interpolates offsets from base order, zero at neutral. Stable ties use base-sorted indices. Resolve only keyed layers; sort reusable traversal only when effective order changes. Mask/mesh indices stay intact. Static models have no dynamic plan.

Inspector selects an active non-physics parameter, edits endpoint (and imported intermediate) offsets, clears tracks, explicitly applies one curve to consumers sharing an existing mask. One undo transaction. Relative base order stays intact. This is shared-offset authoring, not true isolated hierarchical groups or offscreen compositing. No automatic depth inference, remote operation, engine, asset or APK. Older runtimes may ignore the optional field; do not deliver keyed models to an unverified older runtime. Static models remain compatible.

Tests: parse/save round-trip, neutral, grouped undo/redo, invalid inputs and real browser pixels during turn and return with nested masks. Physical device QA and reference visual comparison remain unverified.

## Coverage grouping and partial motion transfer

The existing shared-mask grouping now compares the coverage mode (flat versus nested) and, for keyed occlusion, the parameter and amounts as well as the source IDs. Consumers with different coverage semantics are not moved together implicitly. The Inspector avoids overwriting different authored order curves when applying a group edit. This remains authoring grouping, not an offscreen composite pass.

The existing normalized-surface / shared-parent seam transfer now merges source and target authored stops on explicit replacement. Sampling uses the same clamped linear semantics as engine warp evaluation, retaining exact original values at existing stops. Untouched vertices retain their original piecewise-linear motion; unrelated channels, neutral, UV, rest, source and topology remain unchanged. Existing seam correspondence, work, fold, neutral landing and batch review gates remain. New tests cover differing stop grids, partial weights, source immutability and distinct mask coverage groups. No support added for incompatible parents or 2D warp transfer. No reference binary inspected, physical-device benchmark or claim of true isolated compositing.

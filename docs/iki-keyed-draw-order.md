# Parameter-keyed draw order (local authoring)

Reference evidence: official Live2D documentation https://docs.live2d.com/en/cubism-editor-manual/draworder/ and https://docs.live2d.com/en/cubism-editor-manual/drawing-order-group/ describe parameter-keyed paint order and group-local ordering. Specific Mao draw-order tracks and Aka binary were not inspected this batch. No parity claim.

Iki previously sorted parts once on load. Optional per-part orderTrack interpolates offsets from base order, zero at neutral. Stable ties use base-sorted indices. Resolve only keyed layers; sort reusable traversal only when effective order changes. Mask/mesh indices stay intact. Static models have no dynamic plan.

Inspector selects an active non-physics parameter, edits endpoint (and imported intermediate) offsets, clears tracks, explicitly applies one curve to consumers sharing an existing mask. One undo transaction. Relative base order stays intact. This is shared-offset authoring, not true isolated hierarchical groups or offscreen compositing. No automatic depth inference, remote operation, engine, asset or APK. Older runtimes may ignore the optional field; do not deliver keyed models to an unverified older runtime. Static models remain compatible.

Tests: parse/save round-trip, neutral, grouped undo/redo, invalid inputs and real browser pixels during turn and return with nested masks. Physical device QA and reference visual comparison remain unverified.

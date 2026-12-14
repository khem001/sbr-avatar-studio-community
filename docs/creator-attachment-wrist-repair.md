# Bounded attachment repair and wrist integration

- Auto-generated flexible accessory attachment: retain the existing full differential field if the combined gradient check passes. Otherwise try 75% and 50% of differential motion over rigid parent carry; fall back to existing rigid follow if neither passes. No texture or geometry changes, no edits to saved models. Full landed pose review still gates the new draft.
- Do not generate a silhouette wrist when an explicitly separate hand or swapped forearm owns the motion. Preserve this choice during landmark fallback. The silhouette wrist now requires overlapping consecutive painted rows across the observed wrist and palm bands.
- Include silhouette wrist keys and midpoint values in existing shoulder/elbow/body-roll pose sweep.
- Existing real engine and checks retained. This is bounded attachment repair, not arbitrary mesh welding, hidden-art reconstruction, independent finger bones, or full semantic model inference. Device visual QA remains required.

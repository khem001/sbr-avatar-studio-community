# Semantic and wrist evidence upgrade

- Imported AnimeSeg palette components: use dominant supported connected component per class, reject competing components, retain source binding and role/pixel limits. This is evidence processing, not a new local inference model.
- Existing hanging arm forearm part: optional bounded wrist shear with unchanged UVs and elbow attachment, only for persistent narrowing followed by a wider palm. No separate engine or texture, no invented finger bones. Missing evidence retains the old mesh. Pose forearm remains unchanged.
- Body split template: require stable central gap and overlapping regions across the existing persistence band.
- Independent fingers, hand tracking, local semantic inference and full-character templates remain future work. Android visual quality still requires device testing.

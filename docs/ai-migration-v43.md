# ChatGPT-first AI migration — staged plan

## Actual current dependencies
- AiModelCenterActivity, AiModelBank and AiModelFiles manage local image ONNX imports, downloads, integrity and model roles.
- ImageCutoutActivity directly invokes AnimeMaskInference (ISNet), SamMaskInference (MobileSAM), and InpaintInference (MI-GAN). ImageAiRuntime and SamEmbeddingCache support image inference. ImageProjectArchive persists masks, point prompts and inpaint results.
- MainActivity exposes the image Model Center. Existing saved image projects must remain readable.
- Keep ImageMaskEngine, polygon selection, pixel/alpha manipulation, manual editing, layer tools, export, mesh, rig and physics. Keep MediaPipe face/pose/hand tracking; these are real-time local inference.
- ONNX Runtime is shared with voice; removing the image model center alone does not justify removing ONNX or the voice engine.

## Migration gates
1. Verify generic Connect operations (crop, mask, brush, composite, rig) and round-trip PNG/alpha output in actual editor; owner-controlled Hub stays private. A plugin operation is not proof of semantic segmentation or generative inpainting equivalence.
2. Make image inference optional/deprecated at the UI boundary only after test fixtures and clear fallback. Retain loading/export of existing project assets and manual editing. No deletion of user model files or drafts.
3. Remove image-specific inference code and model management only when replacement is accepted and saved-project compatibility is verified. Keep pure image math as needed and test coverage; revise notices and dependency inventory.
4. Assess voice module isolation separately. Keep stream audio behavior and fallback, and test actual Android inference before changes to runtime packaging.
5. No paid API, automatic external inference, upload of private images, or claim of offline AI parity. Community offline manual tools must work without any Hub.

Status: inventory and migration gates only. No image AI function or model file has been removed by V4.3.0.

## V4.3.1 — default-off image inference and PNG handoff
Default builds hide Model Center and prevent local ISNet/MobileSAM/MI-GAN execution. Existing image inference sources and ONNX dependency remain for compatibility and optional legacy build (-PsbrLegacyImageAi=true). The Creator now accepts explicitly selected opaque grayscale PNG masks or alpha-channel PNGs through Android file selection; dimensions must match the source, bounded decode, no automatic resampling. Import keeps the source unchanged and can feed Polygon, layer save and export. Existing saved masks/results and SAM prompts remain readable; default build opens old prompt mode as Polygon without running inference. No automatic upload or Hub transfer; obtain/export the PNG from the authorized tool separately. No semantic segmentation or generative inpainting parity is claimed. Validate on device before removing legacy code, and do not delete model files or drafts. Voice and tracking unchanged. New JVM test covers grayscale/alpha, round-trip and invalid inputs; Android integration not yet verified.

## V4.8.0-alpha.7.2 — source retirement
Legacy image-model runtime, model center, and build switch removed from current source. Previous implementation remains in Git history. Saved v1 archives retain background/mask/result/original pixels, bounded legacy point metadata and adopted inpaint result handling. PNG mask import and polygon intersection remain. No user model files or projects deleted, no inference parity or physical-device compatibility claimed; verify retained project fixtures and personal build before promotion. Voice ONNX and MediaPipe unchanged.

## Narrow local MobileSAM reintroduction (Android-first)
Reuses the historical MobileSAM tensor adapter, prompt geometry and one-image embedding cache with the existing ONNX Runtime Android dependency. Does not restore the retired general model center, arbitrary roles, legacy build switch, ISNet or MI-GAN. Only two exact pinned files are accepted through explicit SAF import into pinned-sam-v1, streamed at <=40 MiB per file, SHA-256 verified before atomic adoption and every inference. No weights bundled, no automatic download/upload, no new site or plugin. Existing Image & Mask Editor offers positive/negative prompt mode, actual ONNX encoder/decoder, source-alpha preservation and optional imported background mask intersection, aligned PNG layer export to the existing Creator flow. Original project format retained. Cache is one source identity and cleared on source change/stop/destroy; two CPU threads, memory guard and sequential sessions. No semantic role detection, hidden art generation, matting parity or actual on-device model proof yet. Pure JVM tests cover geometry, digest, refusal and cancellation. Upstream artifacts: https://huggingface.co/Acly/MobileSAM/tree/110a69d4d334025870f6cc410e6fb6d56c549157 ; upstream source https://github.com/ChaoningZhang/MobileSAM ; review exact weight rights before distribution. Device QA and real model execution remain required.

The retired-source CI guard is updated only for the five explicitly approved MobileSAM source files, preserving all old bans on the general model manager, other retired inference adapters, manifest activities, duplicate renderers and polling. It also checks that both model digests are verified, inference is serialized and no model downloader was introduced. All normal compile and JVM checks remain enabled.

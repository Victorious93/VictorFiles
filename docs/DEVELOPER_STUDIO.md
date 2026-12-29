# Developer Studio

Select one local PNG in Files and open Tools → NinePatch editor. Use zero-based inclusive ranges such as 1-4,7-9. Top and left define stretching. Bottom and right define optional content bounds. Save writes a sibling -edited.9.png. Only source images with transparent borders and black marks are supported. Compare the original interior with a sampled 2× width or height preview. The preview illustrates stretch bands only, without content padding.

Browse DEX → class → method → Flow. Tap a destination to navigate. Show graph connects instructions with arrows. Select a card to highlight its outgoing branches and use the horizontally scrollable destination buttons to follow a path. Catch paths use the error color. Find returns to the selected instruction. Use − or + for 60–160% zoom and tap the percentage to reset. Dense paths can share one of six lanes. Above 600 branch links only the selected instruction's branch lines are drawn. Show list retains the text view. Source restores the smali. Packed and sparse switches show case and default links. Catch links identify protected ranges, including instructions that cannot throw. Data payloads are omitted. Charts limit switches to 512 cases and combined case and handler links to 20,000.

## DEX ↔ JAR (experimental)

Select 1–32 local .dex files in one folder or one .jar in Files, then open Tools → DEX ↔ JAR. Output goes beside the input as NAME-converted.jar or NAME-converted.dex. Multiple DEX files are processed in filename order into FIRST-combined.jar. Duplicate classes abort the entire conversion. Existing results are preserved. Only process trusted build artifacts. This runs in the app process.

DEX inputs (035, 037, 038, 039) or a compatible JAR, up to 2,048 classes and 8 MiB input (also 8 MiB expanded JAR). Limits apply to the whole selection. No desugaring, resources or signature preservation. Class counts are checked. Translation can change behavior. Validate the output before use.

Uses [dex-translator 2.4.33](https://github.com/ThexXTURBOXx/dex2jar/tree/2.4.33) and its bundled dx. Review the binary record reader when upgrading. Do not add a second dx or ASM core jar.

## Offline instruction guide

In Flow, choose Instructions to search 224 standard non-payload instructions from smali-dexlib2 3.0.9. Search by mnemonic, format or description, for example “branch zero 21t”. In Show graph, tap a node and select Explain to start with its opcode. All clears the search. Examples are illustrative fragments for selected instructions. The catalog excludes optimized-only instructions. Refresh names and formats when updating dexlib2.

## JAR → multidex ZIP

Select one compatible JAR and choose Tools → JAR → multidex ZIP. The compiler splits at a 60,000 index budget as needed. Small inputs produce only classes.dex. Further parts are classes2.dex, classes3.dex and so on. The ZIP is limited to 32 parts and 16 MiB of DEX data. VictorFiles verifies the total class count before saving. This is a bytecode archive without APK resources or signing.

## Java compatibility

Java 8 and earlier remain the baseline. For Java 9–17, the converter checks each class with ASM and re-emits compatible bytecode in a temporary JAR. It rejects preview files, modern interfaces, modules, records, nest metadata and dynamic calls such as modern string concatenation. Recompile unsupported sources with `javac --release 8` where possible. This does not backport newer Java APIs or guarantee Android runtime behavior.

## Backlog

- Add cancellation and modern Java desugaring. Complete license notices before release.
- Integrate cross-file navigation, tabs, translation, XML layout previews, build diagnostics and rollback with existing tools.
- Extend offline assistance, compatibility checks and version comparisons. Keep VictorRoute, DroidCommand-AI and VictorLinux synchronization optional.

## Translation review

In Translate, open Review XML to search every resource, compare two existing locales and filter blank targets. Paste plain resources XML and tap Review XML. Stage all replaces the current draft, including rows hidden by search. Switching locales clears a draft for the previous pair. Apply reviewed draft writes a separate ARSC file and refuses to overwrite a prior export.

Use single-line string entries with literal text and XML escaping. Android source escape sequences are not compiled. Styled strings, plurals, arrays, blank targets, missing or ambiguous keys and duplicate entries are unsupported. The review checks common printf tokens and permits reordered indexed placeholders. Inspect the draft before applying. Use Add a new language for a new locale.

import type { IkiPlayer } from "@ikijs/engine";
import { IkiFormatError } from "@ikijs/format";
import { useRef, useState } from "react";

import { Inspector } from "./Inspector";
import { openSbrModel } from "./sbr-model-import";
import { androidHost } from "./sbr-native";
import { PartsTree } from "./PartsTree";
import { SbrRigTools } from "./SbrRigTools";
import { SbrLocalSource } from "./SbrLocalSource";
import { Preview } from "./Preview";
import { useEditorStore } from "./store";
import { useReloadPreview } from "./useReloadPreview";

function downloadIki(filename: string, json: string): void {
  const blob = new Blob([json], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

// 3-column shell. App owns the imperative playerRef and calls the single
// load owner (useReloadPreview) once. Tree (left) + inspector (right) edit the
// document; the center preview + initial load + parameter sliders are fully
// working. Export button validates + downloads the .iki file.
export function App() {
  const [panels,setPanels]=useState<"auto"|"layers"|"inspector"|"canvas">("auto");
  const playerRef = useRef<IkiPlayer | null>(null);
  useReloadPreview(playerRef);

  const doc = useEditorStore((s) => s.doc);
  const exportError = useEditorStore((s) => s.exportError);
  const setExportError = useEditorStore((s) => s.setExportError);
  const editError = useEditorStore((s) => s.editError);
  const generatorError=useEditorStore(s=>s.generatorError);
  const importing=useEditorStore(s=>s.importing);
  const importProgress=useEditorStore(s=>s.importProgress);

  function handleExport() {
    try {
      useEditorStore.getState().prepareForExport();
      const json = doc.serialize();
      downloadIki(`${doc.getModel().name}.iki`, json);
      setExportError(null);
    } catch (e) {
      setExportError(e instanceof IkiFormatError ? e.message : String(e));
    }
  }

  return (
    <div className="sbr-workspace">
    {androidHost&&<nav className="sbr-panel-toolbar" aria-label="Workspace panels">
      {([["auto","Auto"],["layers","Layers"],["inspector","Inspector"],["canvas","Canvas"]] as const).map(([mode,label])=>
        <button type="button" key={mode} aria-pressed={panels===mode} onClick={()=>setPanels(mode)}>{label}</button>)}
    </nav>}
    {androidHost&&(exportError||editError||generatorError||importing)&&<div className="sbr-workspace-status" role={exportError||editError||generatorError?"alert":"status"}>{exportError||editError||generatorError||importProgress||"Importing…"}</div>}
    <div className={"sbr-editor-shell"+(androidHost?" sbr-android-editor":"")} data-panels={panels} style={{ display: "flex", flex: 1, overflow: "hidden" }}>
      <aside className="sbr-layers-panel" aria-label="Layers panel"
        style={{
          width: 220,
          background: "#1c1d24",
          borderRight: "1px solid #2a2b33",
          padding: "16px 12px",
          overflowY: "auto",
        }}
      >
        {!androidHost&&<p style={{ margin: "0 0 12px", fontSize: 11, color: "#9a9aa5" }}>
          <a
            href="../"
            target="_blank"
            rel="noreferrer"
            style={{ color: "inherit" }}
          >
            Iki home
          </a>{" "}
          ·{" "}
          <a
            href="https://github.com/zeikar/iki"
            target="_blank"
            rel="noreferrer"
            style={{ color: "inherit" }}
          >
            Star on GitHub
          </a>
        </p>}
        <label className="sbr-open">Open .iki model
          <input aria-label="Open .iki model" type="file" accept=".iki,.sbrmesh3,application/json"
            onChange={async (event) => {
              const file = event.currentTarget.files?.[0];
              event.currentTarget.value = "";
              if (!file || !window.confirm("Replace the current editor workspace? Export unsaved changes first.")) return;
              try { await openSbrModel(file); }
              catch (e) { useEditorStore.getState().setExportError(String(e)); }
            }} />
        </label>
        <PartsTree />
      </aside>

      <Preview playerRef={playerRef} />

      <aside className="sbr-inspector-panel" aria-label="Inspector panel"
        style={{
          width: 260,
          background: "#1c1d24",
          borderLeft: "1px solid #2a2b33",
          padding: "16px 12px",
          display: "flex",
          flexDirection: "column",
          gap: 12,
          overflowY: "auto",
        }}
      >
        <SbrLocalSource />
        <Inspector />
        <SbrRigTools key={doc.getModel().name} />
        {!androidHost&&editError && (
          <p
            style={{
              margin: 0,
              padding: "8px 10px",
              background: "#3a1a1a",
              border: "1px solid #7a2a2a",
              borderRadius: 4,
              color: "#f08080",
              fontSize: 12,
              wordBreak: "break-word",
            }}
          >
            {editError}
          </p>
        )}
        {!androidHost&&exportError && (
          <p
            style={{
              margin: 0,
              padding: "8px 10px",
              background: "#3a1a1a",
              border: "1px solid #7a2a2a",
              borderRadius: 4,
              color: "#f08080",
              fontSize: 12,
              wordBreak: "break-word",
            }}
          >
            {exportError}
          </p>
        )}
        <button
          type="button"
          hidden={androidHost}
          onClick={handleExport}
          style={{ marginTop: "auto" }}
        >
          Export .iki
        </button>
      </aside>
    </div>
    </div>
  );
}

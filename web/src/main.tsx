import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import iconUrl from "@assets/icon.svg";
import { App } from "./App";
import "./styles/tokens.css";
import "./styles/app.css";
import "./styles/maps.css";
import "./styles/index.css";
import "./styles/plan.css";
import "./styles/pickers.css";
import "./styles/motion.css";
import "./styles/tailwind.css";

function attachFavicon() {
  let link = document.querySelector<HTMLLinkElement>('link[rel="icon"]');
  if (!link) {
    link = document.createElement("link");
    link.rel = "icon";
    link.type = "image/svg+xml";
    document.head.appendChild(link);
  }
  link.href = iconUrl;
}

attachFavicon();

const rootEl = document.getElementById("root");
if (!rootEl) {
  throw new Error("Root element #root not found");
}

createRoot(rootEl).render(
  <StrictMode>
    <App />
  </StrictMode>,
);

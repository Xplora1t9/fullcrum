import { createFileRoute, Link } from "@tanstack/react-router";
import { CutlistApp } from "@/components/cutlist-app";

export const Route = createFileRoute("/cutlist")({
  component: CutlistPage,
});

function CutlistPage() {
  return (
    <>
      <p style={{ margin: "16px 20px 0" }}>
        <Link to="/">Back to the monitor</Link>
      </p>
      <CutlistApp />
    </>
  );
}
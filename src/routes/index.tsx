import { createFileRoute } from "@tanstack/react-router";
import { CutlistApp } from "@/components/cutlist-app";

export const Route = createFileRoute("/")({
  component: CutlistApp,
});

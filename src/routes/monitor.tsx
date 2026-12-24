import { createFileRoute } from "@tanstack/react-router";
import { WorldMonitor } from "@/components/world-monitor";

export const Route = createFileRoute("/monitor")({
  component: WorldMonitor,
});

import { createFileRoute } from "@tanstack/react-router";
import { WorldMonitor } from "@/components/world-monitor";

export const Route = createFileRoute("/")({
  component: Home,
});

function Home() {
  return <WorldMonitor />;
}
import { createFileRoute, redirect } from "@tanstack/react-router";

export const Route = createFileRoute("/cutlist")({
  beforeLoad: () => {
    throw redirect({ to: "/" });
  },
});

import { createServerFn } from "@tanstack/react-start";

export type CutAccount = {
  id: string;
  username: string;
  name: string;
  bio: string;
  followers: number;
  following: number;
};

export type ScanResult = {
  mode: "practice" | "live";
  you: { id: string; username: string; name: string };
  following: number;
  followers: number;
  quiet: CutAccount[];
  truncated: boolean;
  note: string;
};

export type CutResult =
  | { ok: true; remaining: number | null; resetAt: number | null }
  | { ok: false; message: string; retryAt: number | null };

const DEMO_YOU = { id: "practice", username: "you", name: "Your account" };

const DEMO_QUIET: CutAccount[] = [
  ["harborline", "Harbor Line", "Night shifts and harbor lights.", 842, 1204],
  ["paperorchard", "Paper Orchard", "Print studio. Slow replies.", 310, 980],
  ["kilnroom", "Kiln Room", "Clay, ash, and long fires.", 1904, 640],
  ["northledger", "North Ledger", "Notes from a cold desk.", 128, 2100],
  ["vellumco", "Vellum Co", "Blank books, full queues.", 5400, 88],
  ["saltroute", "Salt Route", "Coastal freight and weather.", 76, 1500],
  ["lowlantern", "Low Lantern", "One lamp, many drafts.", 233, 890],
  ["brassindex", "Brass Index", "Catalogues and quiet rooms.", 61, 3400],
  ["ochrestudio", "Ochre Studio", "Pigment, paper, no DMs.", 4102, 40],
  ["tideledger", "Tide Ledger", "What the water kept.", 19, 760],
  ["marrowpress", "Marrow Press", "Small editions. Late posts.", 980, 2200],
  ["cinderfield", "Cinder Field", "After the burn, the count.", 455, 455],
  ["quietmeridian", "Quiet Meridian", "Maps with the names worn off.", 12, 6400],
  ["glasskiln", "Glass Kiln", "Heat, then clarity.", 2701, 15],
  ["woolmarket", "Wool Market", "Seasonal, not social.", 88, 300],
  ["ashwharf", "Ash Wharf", "Coal, rope, and no replies.", 44, 1800],
  ["linenhour", "Linen Hour", "Cloth counted at dusk.", 210, 960],
  ["copperlane", "Copper Lane", "Wire and late invoices.", 67, 2400],
  ["reedhouse", "Reed House", "Baskets. Rarely online.", 390, 70],
  ["nightindex", "Night Index", "A list that never writes back.", 8, 5100],
  ["saltkiln", "Salt Kiln", "Preserve, then forget.", 150, 1500],
  ["paleledger", "Pale Ledger", "Columns with no names.", 33, 890],
  ["ironorchard", "Iron Orchard", "Tools, not followers.", 720, 40],
  ["duskroute", "Dusk Route", "Left the road years ago.", 5, 2200],
].map(([username, name, bio, followers, following], index) => ({
  id: `d${index + 1}`,
  username: String(username),
  name: String(name),
  bio: String(bio),
  followers: Number(followers),
  following: Number(following),
}));

function practiceScan(): ScanResult {
  return {
    mode: "practice",
    you: DEMO_YOU,
    following: DEMO_QUIET.length + 9,
    followers: 9,
    quiet: DEMO_QUIET,
    truncated: false,
    note: "Practice list. Nothing on X changes.",
  };
}

type XUser = {
  id?: string;
  username?: string;
  name?: string;
  description?: string;
  public_metrics?: { followers_count?: number; following_count?: number };
};

async function xFetch(token: string, path: string, method = "GET") {
  const res = await fetch(`https://api.x.com${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}` },
  });
  const text = await res.text();
  let body: unknown = null;
  try {
    body = text ? JSON.parse(text) : null;
  } catch {
    body = null;
  }
  return { res, body };
}

function rateStamp(res: Response) {
  const remainingRaw = res.headers.get("x-rate-limit-remaining");
  const resetRaw = res.headers.get("x-rate-limit-reset");
  const resetSec = resetRaw ? Number(resetRaw) : NaN;
  const remaining = remainingRaw != null && remainingRaw !== "" ? Number(remainingRaw) : null;
  return {
    remaining: remaining != null && Number.isFinite(remaining) ? remaining : null,
    resetAt: Number.isFinite(resetSec) ? resetSec * 1000 : null,
  };
}

function xMessage(status: number, body: unknown) {
  const record = body && typeof body === "object" ? (body as Record<string, unknown>) : {};
  const detail = typeof record.detail === "string" ? record.detail : "";
  const title = typeof record.title === "string" ? record.title : "";
  const errors = Array.isArray(record.errors) ? record.errors : [];
  const first = errors[0] && typeof errors[0] === "object" ? (errors[0] as { message?: string }).message : "";
  if (status === 401 || status === 403) {
    return "X refused that token. It has to be a user token with permission to read and change follows, not an app-only key.";
  }
  if (status === 429) return "X paused this. The queue will continue when the limit lifts.";
  return first || detail || title || `X returned ${status}.`;
}

async function collect(token: string, path: string) {
  const out: XUser[] = [];
  let pagination = "";
  let truncated = false;
  for (let page = 0; page < 15; page++) {
    const query = new URLSearchParams({
      max_results: "1000",
      "user.fields": "username,name,description,public_metrics",
    });
    if (pagination) query.set("pagination_token", pagination);
    let { res, body } = await xFetch(token, `${path}?${query.toString()}`);
    if (res.status === 400) {
      query.set("max_results", "100");
      const retry = await xFetch(token, `${path}?${query.toString()}`);
      res = retry.res;
      body = retry.body;
    }
    if (res.status === 429) {
      if (!out.length) throw new Error(xMessage(res.status, body));
      truncated = true;
      break;
    }
    if (!res.ok) throw new Error(xMessage(res.status, body));
    const record = body && typeof body === "object" ? (body as { data?: XUser[]; meta?: { next_token?: string } }) : {};
    if (Array.isArray(record.data)) out.push(...record.data);
    const next = record.meta?.next_token || "";
    if (!next) return { users: out, truncated };
    pagination = next;
  }
  truncated = true;
  return { users: out, truncated };
}

function toAccount(user: XUser): CutAccount | null {
  if (!user.id || !user.username) return null;
  return {
    id: user.id,
    username: user.username,
    name: user.name || user.username,
    bio: (user.description || "").slice(0, 140),
    followers: user.public_metrics?.followers_count || 0,
    following: user.public_metrics?.following_count || 0,
  };
}

async function liveScan(token: string): Promise<ScanResult> {
  const me = await xFetch(token, "/2/users/me?user.fields=username,name,public_metrics");
  if (!me.res.ok) throw new Error(xMessage(me.res.status, me.body));
  const meBody = me.body as { data?: XUser };
  const meUser = meBody.data;
  if (!meUser?.id) throw new Error("X did not return your account.");
  const [following, followers] = await Promise.all([
    collect(token, `/2/users/${meUser.id}/following`),
    collect(token, `/2/users/${meUser.id}/followers`),
  ]);
  const back = new Set(followers.users.map((user) => user.id).filter(Boolean));
  const quiet = following.users
    .filter((user) => user.id && user.id !== meUser.id && !back.has(user.id))
    .map(toAccount)
    .filter((user): user is CutAccount => !!user);
  return {
    mode: "live",
    you: { id: meUser.id, username: meUser.username || "you", name: meUser.name || "Your account" },
    following: following.users.length,
    followers: followers.users.length,
    quiet,
    truncated: following.truncated || followers.truncated,
    note: "Live list from your X account.",
  };
}

export const scanFollows = createServerFn({ method: "POST" })
  .inputValidator((input: { token?: string }) => ({
    token: String(input?.token || "").trim(),
  }))
  .handler(async ({ data }): Promise<ScanResult> => {
    if (!data.token || data.token === "practice") return practiceScan();
    if (data.token.length < 20) {
      throw new Error("That token is too short to be an X user token.");
    }
    return liveScan(data.token);
  });

export const unfollowOne = createServerFn({ method: "POST" })
  .inputValidator((input: { token?: string; targetId?: string; sourceId?: string }) => ({
    token: String(input?.token || "").trim(),
    targetId: String(input?.targetId || "").trim(),
    sourceId: String(input?.sourceId || "").trim(),
  }))
  .handler(async ({ data }): Promise<CutResult> => {
    if (!data.targetId) return { ok: false, message: "Missing account.", retryAt: null };
    if (!data.token || data.token === "practice") return { ok: true, remaining: null, resetAt: null };
    let sourceId = /^[0-9]{1,19}$/.test(data.sourceId) ? data.sourceId : "";
    if (!sourceId) {
      const me = await xFetch(data.token, "/2/users/me");
      if (!me.res.ok) return { ok: false, message: xMessage(me.res.status, me.body), retryAt: rateStamp(me.res).resetAt };
      sourceId = (me.body as { data?: { id?: string } })?.data?.id || "";
    }
    if (!sourceId) return { ok: false, message: "X did not return your account.", retryAt: null };
    const cut = await xFetch(data.token, `/2/users/${sourceId}/following/${encodeURIComponent(data.targetId)}`, "DELETE");
    const stamp = rateStamp(cut.res);
    if (cut.res.status === 429) {
      return { ok: false, message: "X paused unfollows. The rest stay queued.", retryAt: stamp.resetAt };
    }
    if (!cut.res.ok) return { ok: false, message: xMessage(cut.res.status, cut.body), retryAt: null };
    return { ok: true, remaining: stamp.remaining, resetAt: stamp.resetAt };
  });

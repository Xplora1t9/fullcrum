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

const DEMO_YOU = { id: "practice", username: "you", name: "Your account" };

const DEMO_QUIET: CutAccount[] = [
  { id: "d1", username: "harborline", name: "Harbor Line", bio: "Night shifts and harbor lights.", followers: 842, following: 1204 },
  { id: "d2", username: "paperorchard", name: "Paper Orchard", bio: "Print studio. Slow replies.", followers: 310, following: 980 },
  { id: "d3", username: "kilnroom", name: "Kiln Room", bio: "Clay, ash, and long fires.", followers: 1904, following: 640 },
  { id: "d4", username: "northledger", name: "North Ledger", bio: "Notes from a cold desk.", followers: 128, following: 2100 },
  { id: "d5", username: "vellumco", name: "Vellum Co", bio: "Blank books, full queues.", followers: 5400, following: 88 },
  { id: "d6", username: "saltroute", name: "Salt Route", bio: "Coastal freight and weather.", followers: 76, following: 1500 },
  { id: "d7", username: "lowlantern", name: "Low Lantern", bio: "One lamp, many drafts.", followers: 233, following: 890 },
  { id: "d8", username: "brassindex", name: "Brass Index", bio: "Catalogues and quiet rooms.", followers: 61, following: 3400 },
  { id: "d9", username: "ochrestudio", name: "Ochre Studio", bio: "Pigment, paper, no DMs.", followers: 4102, following: 40 },
  { id: "d10", username: "tideledger", name: "Tide Ledger", bio: "What the water kept.", followers: 19, following: 760 },
  { id: "d11", username: "marrowpress", name: "Marrow Press", bio: "Small editions. Late posts.", followers: 980, following: 2200 },
  { id: "d12", username: "cinderfield", name: "Cinder Field", bio: "After the burn, the count.", followers: 455, following: 455 },
  { id: "d13", username: "quietmeridian", name: "Quiet Meridian", bio: "Maps with the names worn off.", followers: 12, following: 6400 },
  { id: "d14", username: "glasskiln", name: "Glass Kiln", bio: "Heat, then clarity.", followers: 2701, following: 15 },
  { id: "d15", username: "woolmarket", name: "Wool Market", bio: "Seasonal, not social.", followers: 88, following: 300 },
];

function practiceScan(): ScanResult {
  return {
    mode: "practice",
    you: DEMO_YOU,
    following: 24,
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

async function xFetch(token: string, path: string) {
  const res = await fetch(`https://api.x.com${path}`, {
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

function xMessage(status: number, body: unknown) {
  const record = body && typeof body === "object" ? (body as Record<string, unknown>) : {};
  const detail = typeof record.detail === "string" ? record.detail : "";
  const title = typeof record.title === "string" ? record.title : "";
  const errors = Array.isArray(record.errors) ? record.errors : [];
  const first = errors[0] && typeof errors[0] === "object" ? (errors[0] as { message?: string }).message : "";
  if (status === 401 || status === 403) {
    return "X refused that token. It has to be a user token with permission to read and change follows, not an app-only key.";
  }
  if (status === 429) return "X paused this. Wait about 15 minutes, then continue.";
  return first || detail || title || `X returned ${status}.`;
}

async function collect(token: string, path: string) {
  const out: XUser[] = [];
  let pagination = "";
  let truncated = false;
  for (let page = 0; page < 8; page++) {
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
  .handler(async ({ data }): Promise<{ ok: true } | { ok: false; message: string }> => {
    if (!data.targetId) return { ok: false, message: "Missing account." };
    if (!data.token || data.token === "practice") return { ok: true };
    let sourceId = /^[0-9]{1,19}$/.test(data.sourceId) ? data.sourceId : "";
    if (!sourceId) {
      const me = await xFetch(data.token, "/2/users/me");
      if (!me.res.ok) return { ok: false, message: xMessage(me.res.status, me.body) };
      sourceId = (me.body as { data?: { id?: string } })?.data?.id || "";
    }
    if (!sourceId) return { ok: false, message: "X did not return your account." };
    const cut = await fetch(`https://api.x.com/2/users/${sourceId}/following/${encodeURIComponent(data.targetId)}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${data.token}` },
    });
    const text = await cut.text();
    let body: unknown = null;
    try {
      body = text ? JSON.parse(text) : null;
    } catch {
      body = null;
    }
    if (cut.status === 429) return { ok: false, message: "X paused unfollows. Wait about 15 minutes, then continue with whoever is left." };
    if (!cut.ok) return { ok: false, message: xMessage(cut.status, body) };
    return { ok: true };
  });

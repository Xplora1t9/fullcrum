import { createServerFn } from "@tanstack/react-start";

export type Headline = { title: string; link: string; date: string };

export type StreamDesk = {
  id: string;
  name: string;
  videoId: string;
  headlines: Headline[];
};

export type WorldPulse = {
  quakes: { mag: number; place: string; time: number; lat: number; lon: number }[];
  cities: { name: string; temp: number }[];
};

export type MonitorBoard = {
  desks: StreamDesk[];
  pulse: WorldPulse;
  updated: string;
};

const DESKS = [
  { id: "cnn", name: "CNN", handle: "@CNN", fallback: "GotlA1KKWoo", match: /cnn/i, feed: "https://news.google.com/rss/search?q=site:cnn.com+when:1d&hl=en-US&gl=US&ceid=US:en" },
  { id: "aljazeera", name: "Al Jazeera", handle: "@AlJazeeraEnglish", fallback: "gCNeDWCI0vo", match: /al jazeera english/i, feed: "https://www.aljazeera.com/xml/rss/all.xml" },
  { id: "sky", name: "Sky News", handle: "@SkyNews", fallback: "53SxFKpbKDE", match: /^sky news$/i, feed: "https://feeds.skynews.com/feeds/rss/home.xml" },
  { id: "bloomberg", name: "Bloomberg", handle: "@markets", fallback: "QB5BNdBFujE", match: /bloomberg/i, feed: "https://feeds.bbci.co.uk/news/business/rss.xml" },
  { id: "france24", name: "France 24", handle: "@France24_en", fallback: "HvZt-nh9sGg", match: /france 24 english/i, feed: "https://www.france24.com/en/rss" },
  { id: "dw", name: "DW", handle: "@DWNews", fallback: "LuKwFajn37U", match: /dw news/i, feed: "https://rss.dw.com/rdf/rss-en-all" },
  { id: "bbc", name: "BBC", handle: "@BBCNews", fallback: "PmmEevogFZg", match: /^bbc news$/i, feed: "https://feeds.bbci.co.uk/news/world/rss.xml" },
  { id: "alarabiya", name: "Al Arabiya", handle: "@AlArabiyaEnglish", fallback: "nVpH27Si6lk", match: /al arabiya english/i, feed: "https://english.alarabiya.net/tools/rss" },
];

const CITIES = [
  { name: "Lagos", lat: 6.45, lon: 3.39 },
  { name: "London", lat: 51.51, lon: -0.13 },
  { name: "New York", lat: 40.71, lon: -74.01 },
  { name: "Doha", lat: 25.29, lon: 51.53 },
];

export const LIVE_DESKS: StreamDesk[] = DESKS.map((desk) => ({
  id: desk.id,
  name: desk.name,
  videoId: desk.fallback,
  headlines: [],
}));

let cache: { at: number; board: MonitorBoard } | null = null;

function decode(value: string) {
  return value
    .replace(/<!\[CDATA\[|\]\]>/g, "")
    .replace(/<[^>]+>/g, "")
    .replace(/&/g, "&")
    .replace(/</g, "<")
    .replace(/>/g, ">")
    .replace(/"/g, "\"")
    .replace(/&#39;|'/g, "'")
    .replace(/&#(\d+);/g, (_, n: string) => String.fromCharCode(Number(n)))
    .replace(/\s+/g, " ")
    .trim();
}

function tag(block: string, name: string) {
  const match = block.match(new RegExp(`<${name}[^>]*>([\\s\\S]*?)</${name}>`, "i"));
  return match ? decode(match[1]) : "";
}

async function text(url: string, ms: number) {
  const response = await fetch(url, {
    headers: {
      "user-agent": "Mozilla/5.0 (compatible; ElohimMonitor/1.0)",
      accept: "*/*",
      "accept-language": "en-US,en;q=0.9",
    },
    signal: AbortSignal.timeout(ms),
    redirect: "follow",
  });
  if (!response.ok) throw new Error(String(response.status));
  return response.text();
}

function headlinesFrom(xml: string): Headline[] {
  const out: Headline[] = [];
  for (const chunk of xml.split(/<item[\s>]/i).slice(1, 9)) {
    const title = tag(chunk, "title").replace(/\s+-\s+CNN$/i, "");
    const raw = tag(chunk, "link") || tag(chunk, "guid");
    const link = raw.match(/https?:\/\/[^\s<"]+/)?.[0] || "";
    if (!title || !link.startsWith("http")) continue;
    out.push({ title, link, date: tag(chunk, "pubDate") });
  }
  return out.slice(0, 6);
}

async function resolveLive(desk: (typeof DESKS)[number], catalog: { channelTitle?: string; videoId?: string }[]) {
  const hit = catalog.find((row) => row.videoId && desk.match.test(row.channelTitle || ""));
  if (hit?.videoId) return hit.videoId;
  try {
    const html = await text(`https://www.youtube.com/${desk.handle}/live`, 8000);
    const watch = html.match(/"watchEndpoint":\{"videoId":"([\w-]{11})"/);
    if (watch) return watch[1];
    const any = html.match(/"videoId":"([\w-]{11})"/);
    return any?.[1] || desk.fallback;
  } catch {
    return desk.fallback;
  }
}

async function loadDesk(desk: (typeof DESKS)[number], catalog: { channelTitle?: string; videoId?: string }[]): Promise<StreamDesk> {
  const [videoId, headlines] = await Promise.all([
    resolveLive(desk, catalog),
    text(desk.feed, 8000).then(headlinesFrom).catch(() => [] as Headline[]),
  ]);
  return { id: desk.id, name: desk.name, videoId, headlines };
}

async function loadPulse(): Promise<WorldPulse> {
  const [quakes, cities] = await Promise.all([
    text("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/4.5_day.geojson", 8000)
      .then((raw) => {
        const data = JSON.parse(raw) as {
          features?: { properties?: { mag?: number; place?: string; time?: number }; geometry?: { coordinates?: number[] } }[];
        };
        return (data.features || [])
          .map((feature) => ({
            mag: Number(feature.properties?.mag) || 0,
            place: feature.properties?.place || "Unknown",
            time: Number(feature.properties?.time) || 0,
            lat: Number(feature.geometry?.coordinates?.[1]) || 0,
            lon: Number(feature.geometry?.coordinates?.[0]) || 0,
          }))
          .filter((item) => item.place)
          .slice(0, 40);
      })
      .catch(() => []),
    Promise.all(
      CITIES.map(async (city) => {
        try {
          const raw = await text(
            `https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}&current=temperature_2m`,
            7000,
          );
          const data = JSON.parse(raw) as { current?: { temperature_2m?: number } };
          const temp = Number(data.current?.temperature_2m);
          if (!Number.isFinite(temp)) return null;
          return { name: city.name, temp };
        } catch {
          return null;
        }
      }),
    ).then((rows) => rows.filter((row): row is { name: string; temp: number } => !!row)),
  ]);
  return { quakes, cities };
}

export const streamNews = createServerFn({ method: "POST" })
  .validator((input: { refresh?: boolean } | undefined) => ({
    refresh: Boolean(input?.refresh),
  }))
  .handler(async ({ data }): Promise<MonitorBoard> => {
    const now = Date.now();
    if (!data.refresh && cache && now - cache.at < 180_000) return cache.board;
    const catalog = await text("https://live-news-api.tk.gg/api/channels", 8000)
      .then((raw) => JSON.parse(raw) as { channelTitle?: string; videoId?: string }[])
      .catch(() => []);
    const [desks, pulse] = await Promise.all([Promise.all(DESKS.map((desk) => loadDesk(desk, catalog))), loadPulse()]);
    const board = { desks, pulse, updated: new Date().toISOString() };
    cache = { at: now, board };
    return board;
  });

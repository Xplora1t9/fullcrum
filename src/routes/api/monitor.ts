import { createFileRoute } from "@tanstack/react-router";

const UA = "ElohimMonitor/1.0";

type News = { title: string; link: string; source: string; date: string; desk: string };
type Quote = { symbol: string; name: string; price: number; change: number; group: string; unit: string };
type Quake = { mag: number; place: string; time: number; lat: number; lon: number; url: string };
type Spot = { name: string; lat: number; lon: number; temp: number; wind: number; code: number };
type Disaster = { title: string; link: string; date: string; lat: number | null; lon: number | null };
type Fx = { code: string; rate: number };

const FEEDS: { url: string; source: string; desk: string }[] = [
  { url: "https://www.aljazeera.com/xml/rss/all.xml", source: "Al Jazeera", desk: "world" },
  { url: "https://news.google.com/rss/search?q=site:cnn.com+when:1d&hl=en-US&gl=US&ceid=US:en", source: "CNN", desk: "world" },
  { url: "https://feeds.bbci.co.uk/news/technology/rss.xml", source: "BBC Tech", desk: "tech" },
  { url: "https://feeds.bbci.co.uk/news/business/rss.xml", source: "BBC Business", desk: "finance" },
  { url: "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", source: "BBC Science", desk: "science" },
  { url: "https://www.bleepingcomputer.com/feed/", source: "BleepingComputer", desk: "cyber" },
];

const QUOTES: { symbol: string; name: string; group: string; unit: string }[] = [
  { symbol: "^GSPC", name: "S&P 500", group: "finance", unit: "" },
  { symbol: "^IXIC", name: "Nasdaq", group: "finance", unit: "" },
  { symbol: "^DJI", name: "Dow", group: "finance", unit: "" },
  { symbol: "GC=F", name: "Gold", group: "commodity", unit: "/oz" },
  { symbol: "SI=F", name: "Silver", group: "commodity", unit: "/oz" },
  { symbol: "HG=F", name: "Copper", group: "commodity", unit: "/lb" },
  { symbol: "CL=F", name: "Crude", group: "energy", unit: "/bbl" },
  { symbol: "BZ=F", name: "Brent", group: "energy", unit: "/bbl" },
  { symbol: "NG=F", name: "Natural gas", group: "energy", unit: "" },
];

const CITIES: { name: string; lat: number; lon: number }[] = [
  { name: "Lagos", lat: 6.45, lon: 3.39 },
  { name: "London", lat: 51.51, lon: -0.13 },
  { name: "New York", lat: 40.71, lon: -74.01 },
  { name: "Tokyo", lat: 35.68, lon: 139.69 },
  { name: "Dubai", lat: 25.2, lon: 55.27 },
  { name: "Nairobi", lat: -1.29, lon: 36.82 },
  { name: "São Paulo", lat: -23.55, lon: -46.63 },
  { name: "Singapore", lat: 1.35, lon: 103.82 },
];

const FX_CODES = ["EUR", "GBP", "JPY", "CNY", "INR", "BRL", "CAD", "AUD", "NGN", "ZAR", "GHS", "KES"];

let cache: { at: number; body: string } | null = null;

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "public, max-age=60",
      "access-control-allow-origin": "*",
    },
  });
}

async function grab(url: string, ms = 9000): Promise<string> {
  const response = await fetch(url, {
    headers: { "user-agent": UA, accept: "*/*" },
    signal: AbortSignal.timeout(ms),
    redirect: "follow",
  });
  if (!response.ok) throw new Error(String(response.status));
  return response.text();
}

function decode(value: string) {
  return value
    .replace(/<!\[CDATA\[|\]\]>/g, "")
    .replace(/<[^>]+>/g, "")
    .replace(/&/g, "&")
    .replace(/</g, "<")
    .replace(/>/g, ">")
    .replace(/"/g, '"')
    .replace(/&#39;|'/g, "'")
    .replace(/&#(\d+);/g, (_, n: string) => String.fromCharCode(Number(n)))
    .replace(/\s+/g, " ")
    .trim();
}

function tag(block: string, name: string) {
  const match = block.match(new RegExp(`<${name}[^>]*>([\\s\\S]*?)</${name}>`, "i"));
  return match ? decode(match[1]) : "";
}

function rss(xml: string, source: string, desk: string): News[] {
  const out: News[] = [];
  for (const chunk of xml.split(/<item[\s>]/i).slice(1, 9)) {
    const title = tag(chunk, "title");
    const link = tag(chunk, "link") || tag(chunk, "guid");
    if (!title || !link.startsWith("http")) continue;
    out.push({ title, link, source, date: tag(chunk, "pubDate"), desk });
  }
  return out;
}

function point(block: string): { lat: number; lon: number } | null {
  const pair = block.match(/<georss:point>\s*([\d.-]+)\s+([\d.-]+)\s*<\/georss:point>/i);
  if (pair) return { lat: Number(pair[1]), lon: Number(pair[2]) };
  const lat = block.match(/<geo:lat>\s*([\d.-]+)\s*<\/geo:lat>/i);
  const lon = block.match(/<geo:long>\s*([\d.-]+)\s*<\/geo:long>/i);
  if (!lat || !lon) return null;
  return { lat: Number(lat[1]), lon: Number(lon[1]) };
}

async function news(): Promise<News[]> {
  const batches = await Promise.all(
    FEEDS.map(async (feed) => {
      try {
        return rss(await grab(feed.url), feed.source, feed.desk);
      } catch {
        return [];
      }
    }),
  );
  return batches.flat();
}

async function disasters(): Promise<Disaster[]> {
  try {
    const xml = await grab("https://www.gdacs.org/xml/rss.xml", 12000);
    const out: Disaster[] = [];
    for (const chunk of xml.split(/<item[\s>]/i).slice(1, 10)) {
      const title = tag(chunk, "title");
      const link = tag(chunk, "link");
      if (!title) continue;
      const geo = point(chunk);
      out.push({ title, link, date: tag(chunk, "pubDate"), lat: geo ? geo.lat : null, lon: geo ? geo.lon : null });
    }
    return out;
  } catch {
    return [];
  }
}

async function quakes(): Promise<Quake[]> {
  const raw = JSON.parse(await grab("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/4.5_week.geojson")) as {
    features?: { properties?: { mag?: number; place?: string; time?: number; url?: string }; geometry?: { coordinates?: number[] } }[];
  };
  return (raw.features || [])
    .map((feature) => {
      const coords = feature.geometry?.coordinates || [];
      return {
        mag: Number(feature.properties?.mag) || 0,
        place: feature.properties?.place || "Unknown",
        time: Number(feature.properties?.time) || 0,
        lon: Number(coords[0]),
        lat: Number(coords[1]),
        url: feature.properties?.url || "",
      };
    })
    .filter((item) => Number.isFinite(item.lat) && Number.isFinite(item.lon))
    .slice(0, 40);
}

async function markets(): Promise<Quote[]> {
  const rows = await Promise.all(
    QUOTES.map(async (quote) => {
      try {
        const raw = JSON.parse(await grab(`https://query1.finance.yahoo.com/v8/finance/chart/${encodeURIComponent(quote.symbol)}?interval=1d&range=5d`)) as {
          chart?: { result?: { meta?: { regularMarketPrice?: number; chartPreviousClose?: number; regularMarketChangePercent?: number } }[] };
        };
        const meta = raw.chart?.result?.[0]?.meta;
        const price = Number(meta?.regularMarketPrice);
        const prev = Number(meta?.chartPreviousClose);
        let change = Number(meta?.regularMarketChangePercent);
        if (!Number.isFinite(change) && Number.isFinite(prev) && prev !== 0) change = ((price - prev) / prev) * 100;
        if (!Number.isFinite(price)) return null;
        return { ...quote, price, change: Number.isFinite(change) ? change : 0 };
      } catch {
        return null;
      }
    }),
  );
  return rows.filter((row): row is Quote => row !== null);
}

async function crypto(): Promise<{ name: string; price: number; change: number }[]> {
  const raw = JSON.parse(
    await grab("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=usd&include_24hr_change=true"),
  ) as { bitcoin?: { usd?: number; usd_24h_change?: number }; ethereum?: { usd?: number; usd_24h_change?: number } };
  return [
    { name: "Bitcoin", price: Number(raw.bitcoin?.usd) || 0, change: Number(raw.bitcoin?.usd_24h_change) || 0 },
    { name: "Ethereum", price: Number(raw.ethereum?.usd) || 0, change: Number(raw.ethereum?.usd_24h_change) || 0 },
  ].filter((row) => row.price > 0);
}

async function fx(): Promise<Fx[]> {
  const rates: Record<string, number> = {};
  try {
    const data = JSON.parse(await grab("https://api.frankfurter.dev/v1/latest?from=USD")) as { rates?: Record<string, number> };
    Object.assign(rates, data.rates || {});
  } catch {
    /* try the open rate list below */
  }
  if (!rates.NGN) {
    try {
      const data = JSON.parse(await grab("https://open.er-api.com/v6/latest/USD")) as { rates?: Record<string, number> };
      Object.assign(rates, data.rates || {});
    } catch {
      /* currencies stay as far as the first source reached */
    }
  }
  return FX_CODES.filter((code) => typeof rates[code] === "number" && Number.isFinite(rates[code])).map((code) => ({
    code,
    rate: rates[code],
  }));
}

async function climate(): Promise<Spot[]> {
  const rows = await Promise.all(
    CITIES.map(async (city) => {
      try {
        const data = JSON.parse(
          await grab(
            `https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}&current=temperature_2m,weather_code,wind_speed_10m`,
          ),
        ) as { current?: { temperature_2m?: number; weather_code?: number; wind_speed_10m?: number } };
        return {
          ...city,
          temp: Number(data.current?.temperature_2m),
          wind: Number(data.current?.wind_speed_10m) || 0,
          code: Number(data.current?.weather_code) || 0,
        };
      } catch {
        return null;
      }
    }),
  );
  return rows.filter((row): row is Spot => row !== null && Number.isFinite(row.temp));
}

async function bundle() {
  const [newsRows, quakeRows, quoteRows, coinRows, fxRows, skyRows, disasterRows] = await Promise.all([
    news(),
    quakes().catch(() => [] as Quake[]),
    markets(),
    crypto().catch(() => [] as { name: string; price: number; change: number }[]),
    fx(),
    climate(),
    disasters(),
  ]);
  return {
    updated: new Date().toISOString(),
    news: newsRows,
    quakes: quakeRows,
    markets: quoteRows,
    crypto: coinRows,
    fx: fxRows,
    climate: skyRows,
    disasters: disasterRows,
    sources: ["BBC", "BleepingComputer", "USGS", "Yahoo Finance", "CoinGecko", "Frankfurter", "Open-Meteo", "GDACS"],
  };
}

export const Route = createFileRoute("/api/monitor")({
  server: {
    handlers: {
      GET: async () => {
        const now = Date.now();
        if (cache && now - cache.at < 90_000) return json(JSON.parse(cache.body));
        try {
          const body = await bundle();
          cache = { at: now, body: JSON.stringify(body) };
          return json(body);
        } catch {
          if (cache) return json(JSON.parse(cache.body));
          return json({ error: "The feeds did not answer." }, 502);
        }
      },
    },
  },
});

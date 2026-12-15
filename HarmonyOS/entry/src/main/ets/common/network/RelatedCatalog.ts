import type { HomeSection, HomeVideo } from './HomeCatalog';
import type { RelatedContentFeed, RelatedVideoItem } from './AnimeRelatedCatalog';
import type { CatalogDetail, CatalogLanguage } from './VideoCatalog';

export interface NavigationTagItem {
  id: string;
  name: string;
  classType: number;
  index: number;
}

export interface NavigationChannelItem {
  id: string;
  name: string;
  tags: NavigationTagItem[];
}

export interface CatalogCandidateGroups {
  stemHits: RelatedVideoItem[];
  creatorHits: RelatedVideoItem[];
  tagHits: RelatedVideoItem[];
  fallbackHits: RelatedVideoItem[];
}

export interface SeriesRelationEvaluator {
  matchRelation: (currentTitle: string, currentYear: number, candidateTitle: string, candidateYear: number) => string;
  priorityOf: (label: string) => number;
  extractCreators: (director: string | undefined, actor: string | undefined) => string[];
}

interface RawNavTag {
  classifyId?: string | number;
  classifyName?: string;
  classType?: number;
  index?: number;
}

interface RawNavChannel {
  categoryId?: string | number;
  name?: string;
  list?: RawNavTag[];
}

interface RawNavResponse {
  ret?: number;
  data?: { list?: RawNavChannel[] };
}

interface RawCatalogItem {
  mediaKey?: string;
  videoKey?: string;
  title?: string;
  coverImgUrl?: string;
  videoType?: number;
  type?: number;
  contentType?: string;
  typeName?: string;
  mediaType?: string;
  score?: string | number;
  updateStatus?: string;
  publishTime?: string;
  regional?: string;
  director?: string;
  actor?: string;
}

interface RawCatalogDataObject {
  list?: RawCatalogItem[];
  videoList?: RawCatalogItem[];
  items?: RawCatalogItem[];
}

interface RawCatalogListResponse {
  ret?: number;
  data?: RawCatalogItem[] | RawCatalogDataObject;
}

interface RankedSeriesVideo {
  priority: number;
  year: number;
  item: RelatedVideoItem;
}

interface ScoredCandidate {
  bucket: number;
  tieHash: number;
  rawScore: number;
  item: RelatedVideoItem;
}

function strVal(v: string | number | undefined): string {
  if (typeof v === 'number') return Number.isFinite(v) ? String(v) : '';
  return typeof v === 'string' && v.trim() !== 'null' ? v.trim() : '';
}

function parseYearNum(raw: string | undefined): number {
  if (!raw) return 0;
  const m = raw.match(/\b(19|20)\d{2}\b/);
  return m ? Number(m[0]) : 0;
}

export function parseChannelNavigation(payload: string): NavigationChannelItem[] {
  const root: RawNavResponse = JSON.parse(payload) as RawNavResponse;
  const list = root?.data?.list;
  if (!Array.isArray(list)) return [];
  const channels: NavigationChannelItem[] = [];
  list.forEach((ch: RawNavChannel) => {
    const id = strVal(ch?.categoryId);
    const name = strVal(ch?.name);
    if (!id || !name || !Array.isArray(ch.list)) return;
    const tags: NavigationTagItem[] = [];
    ch.list.forEach((t: RawNavTag) => {
      const tid = strVal(t?.classifyId);
      const tname = strVal(t?.classifyName);
      const ctype = Number(t?.classType) || 0;
      const idx = Number(t?.index);
      if (tid && tname && ctype === 1 && idx >= 0 && idx <= 5) {
        tags.push({ id: tid, name: tname, classType: ctype, index: idx });
      }
    });
    if (tags.length > 0) channels.push({ id: id, name: name, tags: tags });
  });
  return channels;
}

export function resolveCatalogChannelId(detail: CatalogDetail): string {
  const typeName = strVal(detail.typeName);
  if (detail.videoType === 3 || typeName.includes('短剧')) return '8';
  if (typeName.includes('综艺')) return '5';
  if (typeName.includes('动漫') || typeName.includes('动画') || detail.videoType === 2) return '6';
  if (typeName.includes('电影') || (detail.videoType === 0 && detail.episodes.length <= 1)) return '3';
  return '4';
}

export function buildConditionFilterPayload(
  channel: NavigationChannelItem,
  genres: string[],
  region: string | undefined,
  size: number = 24
): string {
  const slots: string[] = ['0', '0', '0', '0', '0', '0'];
  for (let i = 0; i < genres.length; i++) {
    const g = genres[i];
    const matched = channel.tags.find((t: NavigationTagItem) => t.name === g || t.name.includes(g) || g.includes(t.name));
    if (matched && slots[matched.index] === '0') {
      slots[matched.index] = matched.id;
      break;
    }
  }
  const cleanRegion = strVal(region);
  if (cleanRegion) {
    const rTag = channel.tags.find((t: NavigationTagItem) => t.name === cleanRegion);
    if (rTag && slots[rTag.index] === '0') slots[rTag.index] = rTag.id;
  }
  return JSON.stringify({ titleid: channel.id, ids: slots.join(','), page: '1', size: String(size) });
}

export function parseCatalogCandidateList(payload: string): RelatedVideoItem[] {
  const root: RawCatalogListResponse = JSON.parse(payload) as RawCatalogListResponse;
  const data = root?.data;
  const items: RawCatalogItem[] = Array.isArray(data)
    ? data
    : (data ? (data.list || data.videoList || data.items || []) : []);
  const result: RelatedVideoItem[] = [];
  const seen: Set<string> = new Set<string>();
  items.forEach((item: RawCatalogItem) => {
    const key = strVal(item?.mediaKey) || strVal(item?.videoKey);
    const title = strVal(item?.title);
    if (!key || !title || seen.has(key)) return;
    seen.add(key);
    const yr = parseYearNum(strVal(item.publishTime));
    result.push({
      mediaKey: key,
      title: title,
      coverUrl: strVal(item.coverImgUrl),
      updateStatus: strVal(item.updateStatus),
      score: strVal(item.score),
      year: yr > 0 ? String(yr) : '',
      contentType: strVal(item.contentType) || strVal(item.typeName),
      mediaType: strVal(item.mediaType) || strVal(item.typeName),
      area: strVal(item.regional),
      videoType: Number(item.videoType ?? item.type ?? 0),
      director: strVal(item.director),
      actor: strVal(item.actor)
    });
  });
  return result;
}

export function flattenHomeSections(sections: HomeSection[]): RelatedVideoItem[] {
  const list: RelatedVideoItem[] = [];
  const seen: Set<string> = new Set<string>();
  sections.forEach((sec: HomeSection) => {
    sec.videos.forEach((v: HomeVideo) => {
      if (v.mediaKey && !seen.has(v.mediaKey)) {
        seen.add(v.mediaKey);
        list.push({
          mediaKey: v.mediaKey,
          title: v.title,
          coverUrl: v.coverUrl,
          updateStatus: v.updateStatus,
          contentType: sec.name,
          mediaType: sec.name
        });
      }
    });
  });
  return list;
}

function mixHash(seedKey: string, candidateKey: string): number {
  const combined = seedKey + '|' + candidateKey;
  let h = 2166136261;
  for (let i = 0; i < combined.length; i++) {
    h ^= combined.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h | 0;
}

export function buildCatalogRelatedFeed(
  detail: CatalogDetail,
  groups: CatalogCandidateGroups,
  evaluator: SeriesRelationEvaluator,
  maxRecommendations: number = 12
): RelatedContentFeed {
  const excluded: Set<string> = new Set<string>([detail.mediaKey]);
  if (Array.isArray(detail.languages)) {
    detail.languages.forEach((lang: CatalogLanguage) => {
      if (lang.mediaKey) excluded.add(lang.mediaKey);
    });
  }

  const currentYear = parseYearNum(detail.publishTime);
  const initialAll: RelatedVideoItem[] = [];
  const initialSeen: Set<string> = new Set<string>();
  const addInitial = (arr: RelatedVideoItem[]): void => {
    arr.forEach((it: RelatedVideoItem) => {
      if (it.mediaKey && !excluded.has(it.mediaKey) && !initialSeen.has(it.mediaKey)) {
        initialSeen.add(it.mediaKey);
        initialAll.push(it);
      }
    });
  };
  addInitial(groups.stemHits);
  addInitial(groups.creatorHits);
  addInitial(groups.tagHits);

  const rankedSeries: RankedSeriesVideo[] = [];
  initialAll.forEach((cand: RelatedVideoItem) => {
    const candYear = parseYearNum(cand.year);
    const rel = evaluator.matchRelation(detail.title, currentYear, cand.title, candYear);
    if (rel) {
      rankedSeries.push({
        priority: evaluator.priorityOf(rel),
        year: candYear > 0 ? candYear : 9999,
        item: {
          mediaKey: cand.mediaKey,
          title: cand.title,
          coverUrl: cand.coverUrl,
          updateStatus: rel,
          score: cand.score,
          year: cand.year,
          contentType: cand.contentType,
          mediaType: cand.mediaType,
          area: cand.area,
          videoType: cand.videoType
        }
      });
    }
  });
  rankedSeries.sort((a: RankedSeriesVideo, b: RankedSeriesVideo) =>
    b.priority !== a.priority ? b.priority - a.priority : a.year - b.year
  );
  const seriesItems = rankedSeries.slice(0, 16).map((r: RankedSeriesVideo): RelatedVideoItem => r.item);
  seriesItems.forEach((s: RelatedVideoItem) => excluded.add(s.mediaKey));

  const pool: RelatedVideoItem[] = initialAll.filter((it: RelatedVideoItem) => !excluded.has(it.mediaKey));
  const poolKeys: Set<string> = new Set<string>(pool.map((it: RelatedVideoItem) => it.mediaKey));
  if (pool.length < maxRecommendations) {
    groups.fallbackHits.forEach((fb: RelatedVideoItem) => {
      if (fb.mediaKey && !excluded.has(fb.mediaKey) && !poolKeys.has(fb.mediaKey)) {
        poolKeys.add(fb.mediaKey);
        pool.push(fb);
      }
    });
  }

  const creatorHitKeys: Set<string> = new Set<string>(groups.creatorHits.map((it: RelatedVideoItem) => it.mediaKey));
  const stemHitKeys: Set<string> = new Set<string>(groups.stemHits.map((it: RelatedVideoItem) => it.mediaKey));
  const creators = evaluator.extractCreators(detail.director, detail.actor);
  const targetGenres = detail.genres || [];
  const channelId = resolveCatalogChannelId(detail);

  const scored: ScoredCandidate[] = pool.map((cand: RelatedVideoItem): ScoredCandidate => {
    let score = 0;
    const candType = (cand.mediaType || '') + ' ' + (cand.contentType || '');
    const candIsShort = cand.videoType === 3 || candType.includes('短剧');
    const candIsMovie = !candIsShort && (candType.includes('电影') || cand.videoType === 0);
    const sameKind = channelId === '8'
      ? candIsShort
      : (channelId === '3' ? candIsMovie : (!candIsShort && !candIsMovie));
    score += sameKind ? 30 : -30;

    const creatorMatched = creatorHitKeys.has(cand.mediaKey) || creators.some((p: string) =>
      Boolean((cand.director && cand.director.includes(p)) || (cand.actor && cand.actor.includes(p)))
    );
    if (creatorMatched) score += 42;
    if (stemHitKeys.has(cand.mediaKey)) score += 18;

    const candTokens = candType.split(/[·・/|,\s]+/).filter((t: string) => t.length > 0);
    let overlap = 0;
    targetGenres.forEach((g: string) => {
      if (candTokens.some((tk: string) => tk === g || tk.includes(g) || g.includes(tk))) overlap++;
    });
    score += overlap * 24;

    if (detail.region && cand.area && detail.region === cand.area) score += 14;
    const candYear = parseYearNum(cand.year);
    if (currentYear > 0 && candYear > 0) {
      const diff = Math.abs(currentYear - candYear);
      if (diff <= 2) score += 8;
      else if (diff <= 5) score += 4;
    }
    const rating = Number(cand.score);
    if (Number.isFinite(rating) && rating > 0 && rating <= 10) score += rating * 1.2;

    return {
      bucket: Math.trunc(score / 12),
      tieHash: mixHash(detail.mediaKey, cand.mediaKey),
      rawScore: score,
      item: cand
    };
  });

  scored.sort((a: ScoredCandidate, b: ScoredCandidate) => {
    if (b.bucket !== a.bucket) return b.bucket - a.bucket;
    if (a.tieHash !== b.tieHash) return a.tieHash - b.tieHash;
    return b.rawScore - a.rawScore;
  });

  return {
    seriesItems: seriesItems,
    recommendations: scored.slice(0, maxRecommendations).map((s: ScoredCandidate): RelatedVideoItem => s.item)
  };
}

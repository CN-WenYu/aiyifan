import type { HomeVideo } from './HomeCatalog';

export interface RelatedVideoItem extends HomeVideo {
  score?: string;
  year?: string;
  contentType?: string;
  mediaType?: string;
  area?: string;
  videoType?: number;
  director?: string;
  actor?: string;
}

export interface RelatedContentFeed {
  seriesItems: RelatedVideoItem[];
  recommendations: RelatedVideoItem[];
}

interface RawAnimekoRelated {
  id?: number;
  relation?: number;
  name?: string;
  nameCn?: string;
  imageLarge?: string;
}

interface RawBangumiImages {
  large?: string;
  common?: string;
  medium?: string;
}

interface RawBangumiRelated {
  id?: number;
  type?: number;
  relation?: string;
  name?: string;
  name_cn?: string;
  images?: RawBangumiImages;
}

interface RawAnimekoRecommendation {
  subjectId?: number;
  subjectName?: string;
  subjectNameCn?: string;
  imageUrl?: string;
  desc1?: string;
  desc2?: string;
  uri?: string;
}

interface RankedAnimeItem {
  priority: number;
  item: RelatedVideoItem;
}

function strVal(v: string | number | undefined): string {
  if (typeof v === 'number') {
    return Number.isFinite(v) ? String(v) : '';
  }
  return typeof v === 'string' && v.trim() !== 'null' ? v.trim() : '';
}

function animeRelationWeight(label: string): number {
  if (label === '前传') return 10;
  if (label === '续集') return 9;
  if (label === '主线') return 8;
  if (label === '衍生') return 7;
  if (label === '番外') return 6;
  if (label === '总集篇') return 5;
  return 1;
}

function extractYear(raw: string): string {
  const m = raw.match(/\b(19|20)\d{2}\b/);
  return m ? m[0] : '';
}

export function upgradeAnimeCover(url: string | undefined): string {
  const clean = strVal(url);
  if (!clean.startsWith('https://')) {
    return '';
  }
  if (clean.includes('static.myani.org/subjects/') && clean.endsWith('/cover/thumb')) {
    return clean.slice(0, clean.length - '/cover/thumb'.length) + '/cover/large';
  }
  return clean;
}

export function parseAnimekoRelatedSubjects(payload: string, excludeSubjectId: number): RelatedVideoItem[] {
  const rows: RawAnimekoRelated[] = JSON.parse(payload) as RawAnimekoRelated[];
  if (!Array.isArray(rows)) return [];
  const ranked: RankedAnimeItem[] = [];
  const seen: Set<string> = new Set<string>();
  rows.forEach((row: RawAnimekoRelated) => {
    const id = Number(row?.id) || 0;
    if (id <= 0 || id === excludeSubjectId) return;
    const mediaKey = 'bangumi:' + String(id);
    const title = strVal(row.nameCn) || strVal(row.name);
    if (!title || seen.has(mediaKey)) return;
    seen.add(mediaKey);
    const code = Number(row.relation) || 0;
    let label = '关联';
    if (code === 2) label = '前传';
    else if (code === 3) label = '续集';
    else if (code === 1) label = '主线';
    else if (code === 11) label = '衍生';
    else if (code === 6) label = '番外';
    else if (code === 5) label = '总集篇';

    ranked.push({
      priority: animeRelationWeight(label),
      item: {
        mediaKey: mediaKey,
        title: title,
        coverUrl: upgradeAnimeCover(row.imageLarge),
        updateStatus: label,
        mediaType: '番剧',
        videoType: 2
      }
    });
  });
  ranked.sort((a: RankedAnimeItem, b: RankedAnimeItem) => b.priority - a.priority);
  return ranked.map((r: RankedAnimeItem): RelatedVideoItem => r.item);
}

export function parseBangumiRelatedSubjects(payload: string, excludeSubjectId: number): RelatedVideoItem[] {
  const rows: RawBangumiRelated[] = JSON.parse(payload) as RawBangumiRelated[];
  if (!Array.isArray(rows)) return [];
  const ranked: RankedAnimeItem[] = [];
  const seen: Set<string> = new Set<string>();
  rows.forEach((row: RawBangumiRelated) => {
    if (!row || Number(row.type) !== 2) return;
    const id = Number(row.id) || 0;
    if (id <= 0 || id === excludeSubjectId) return;
    const mediaKey = 'bangumi:' + String(id);
    const title = strVal(row.name_cn) || strVal(row.name);
    if (!title || seen.has(mediaKey)) return;
    seen.add(mediaKey);
    const rel = strVal(row.relation);
    let label = rel || '关联';
    if (rel === '主线故事') label = '主线';
    else if (rel === '番外篇') label = '番外';
    const cover = strVal(row.images?.large) || strVal(row.images?.common) || strVal(row.images?.medium);
    ranked.push({
      priority: animeRelationWeight(label),
      item: {
        mediaKey: mediaKey,
        title: title,
        coverUrl: cover,
        updateStatus: label,
        mediaType: '番剧',
        videoType: 2
      }
    });
  });
  ranked.sort((a: RankedAnimeItem, b: RankedAnimeItem) => b.priority - a.priority);
  return ranked.map((r: RankedAnimeItem): RelatedVideoItem => r.item);
}

function extractScoreText(text: string): string {
  if (!text) return '';
  const m = text.match(/(?:★\s*)?(\d{1,2}(?:\.\d+)?)\s*分|★\s*(\d{1,2}(?:\.\d+)?)/);
  if (!m) return '';
  const raw = m[1] || m[2] || '';
  const num = Number(raw);
  return num > 0 && num <= 10 ? raw : '';
}

export function parseAnimekoRecommendations(payload: string, excludeSubjectId: number): RelatedVideoItem[] {
  const rows: RawAnimekoRecommendation[] = JSON.parse(payload) as RawAnimekoRecommendation[];
  if (!Array.isArray(rows)) return [];
  const result: RelatedVideoItem[] = [];
  const seen: Set<string> = new Set<string>();
  rows.forEach((row: RawAnimekoRecommendation) => {
    const id = Number(row?.subjectId) || 0;
    const uri = strVal(row?.uri);
    const desc1 = strVal(row?.desc1);
    const desc2 = strVal(row?.desc2);
    const rawImg = strVal(row?.imageUrl);
    if (id <= 0 || id === excludeSubjectId || uri || desc2 === '广告' || rawImg.includes('/ad-images/')) {
      return;
    }
    const mediaKey = 'bangumi:' + String(id);
    const title = strVal(row.subjectNameCn) || strVal(row.subjectName);
    if (!title || seen.has(mediaKey)) return;
    seen.add(mediaKey);
    const yearStr = extractYear(desc1);
    const score = extractScoreText(desc2) || extractScoreText(desc1);
    result.push({
      mediaKey: mediaKey,
      title: title,
      coverUrl: upgradeAnimeCover(rawImg),
      updateStatus: yearStr,
      score: score,
      year: yearStr,
      contentType: '番剧',
      mediaType: '番剧',
      videoType: 2
    });
  });
  return result;
}

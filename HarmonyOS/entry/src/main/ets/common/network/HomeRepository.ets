import { http } from '@kit.NetworkKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { HomeSection, normalizeApi, parseHome } from './HomeCatalog';
import {
  parseAnimekoRecommendations,
  parseAnimekoRelatedSubjects,
  parseBangumiRelatedSubjects,
  RelatedContentFeed,
  RelatedVideoItem
} from './AnimeRelatedCatalog';
import {
  buildCatalogRelatedFeed,
  buildConditionFilterPayload,
  flattenHomeSections,
  NavigationChannelItem,
  parseCatalogCandidateList,
  parseChannelNavigation,
  resolveCatalogChannelId
} from './RelatedCatalog';
import {
  extractPrimaryCreators,
  extractSeriesStem,
  matchSeriesRelation,
  relationPriority
} from './SeriesRelationPolicy';
import { CatalogDetail, CatalogEpisode, parseAnimekoDetail, parseDetail, parsePlayback } from './VideoCatalog';

interface ApiConfiguration {
  api?: string;
}

interface CachedFeedEntry {
  feed: RelatedContentFeed;
  savedAt: number;
}

export class HomeRepository {
  private baseUrl: string = '';
  private cachedSections: HomeSection[] = [];
  private cachedChannels: NavigationChannelItem[] = [];
  private channelsSavedAt: number = 0;
  private relatedCache: Map<string, CachedFeedEntry> = new Map<string, CachedFeedEntry>();

  private async requestHttp(
    url: string,
    method: http.RequestMethod,
    headers: Record<string, string>,
    extraData?: string
  ): Promise<string> {
    const client = http.createHttp();
    try {
      const response = await client.request(url, {
        method: method,
        header: headers,
        extraData: extraData,
        connectTimeout: 10000,
        readTimeout: 10000,
        expectDataType: http.HttpDataType.STRING
      });
      if (response.responseCode < 200 || response.responseCode >= 300) {
        hilog.warn(0x0000, 'CatalogNetwork', 'HTTP %{public}d response: %{public}s', response.responseCode, String(response.result).slice(0, 600));
        if (response.responseCode === 403 && String(response.result).includes('country_banned')) {
          throw new Error('服务暂不支持当前网络所在地区，请联系内容服务提供方');
        }
        throw new Error('HTTP ' + response.responseCode + ' ' + url);
      }
      if (typeof response.result === 'string') {
        return response.result;
      }
      return JSON.stringify(response.result);
    } finally {
      client.destroy();
    }
  }

  private baseHeaders(): Record<string, string> {
    return {
      'User-Agent': 'Aiyifan/1.0',
      'Accept': 'application/json,text/plain,*/*',
      'Accept-Language': 'zh-CN',
      'X-Region': 'cn'
    };
  }

  private async get(url: string, customHeaders?: Record<string, string>): Promise<string> {
    return this.requestHttp(url, http.RequestMethod.GET, customHeaders || this.baseHeaders());
  }

  private async postJson(url: string, body: string): Promise<string> {
    const headers = this.baseHeaders();
    headers['Content-Type'] = 'application/json; charset=UTF-8';
    headers['BundleId'] = 'com.cqcsy.ifvod';
    headers['Version'] = 'V3';
    return this.requestHttp(url, http.RequestMethod.POST, headers, body);
  }

  private async postForm(url: string, key: string, value: string): Promise<string> {
    const headers = this.baseHeaders();
    headers['Content-Type'] = 'application/x-www-form-urlencoded; charset=UTF-8';
    const encoded = encodeURIComponent(key) + '=' + encodeURIComponent(value);
    return this.requestHttp(url, http.RequestMethod.POST, headers, encoded);
  }

  private async resolveBase(): Promise<string> {
    if (this.baseUrl) {
      return this.baseUrl;
    }
    try {
      const config: ApiConfiguration = JSON.parse(await this.get('https://dataexbbff.github.io/rawApp.json')) as ApiConfiguration;
      const configured = typeof config?.api === 'string' ? normalizeApi(config.api) : undefined;
      if (configured) {
        this.baseUrl = configured;
        return configured;
      }
    } catch (_) {
      hilog.warn(0x0000, 'CatalogNetwork', 'Catalog configuration unavailable, using default address for this request');
    }
    return this.baseUrl || 'https://api.tripdata.app/';
  }

  async detail(key: string): Promise<CatalogDetail> {
    if (key.startsWith('bangumi:')) {
      const subjectId = Number(key.slice('bangumi:'.length));
      if (subjectId > 0) {
        const raw = await this.get('https://api.animeko.org/v2/subjects/' + String(subjectId), {
          'User-Agent': 'Aiyifan/1.0 (HarmonyOS; Anime exploration)',
          'Accept': 'application/json'
        });
        return parseAnimekoDetail(raw, subjectId);
      }
    }
    const base = await this.resolveBase();
    return parseDetail(await this.get(base + 'api/Video/VideoDetails?mediaKey=' + encodeURIComponent(key)), key);
  }

  async playback(detail: CatalogDetail, episode: CatalogEpisode, forceRefresh: boolean = false): Promise<string> {
    if (!forceRefresh && /^https?:\/\//.test(episode.mediaUrl)) {
      return episode.mediaUrl;
    }
    const base = await this.resolveBase();
    const query = 'mediaKey=' + encodeURIComponent(detail.mediaKey) + '&videoId=' + episode.uniqueId +
      '&resolution=' + encodeURIComponent(episode.resolution) + '&liveLine=&subtitlePrefer=&videoType=' + detail.videoType;
    return parsePlayback(await this.get(base + 'api/Video/getPlayData?' + query), episode.resolution).mediaUrl;
  }

  async load(): Promise<HomeSection[]> {
    const base = await this.resolveBase();
    const payload = await this.get(base + 'api/List/Index');
    const sections = parseHome(payload);
    if (sections.length > 0) {
      this.cachedSections = sections;
    }
    return sections;
  }

  async relatedFeed(detail: CatalogDetail, maxRecommendations: number = 12): Promise<RelatedContentFeed> {
    const cacheKey = detail.mediaKey + ':' + String(maxRecommendations);
    const hit = this.relatedCache.get(cacheKey);
    if (hit && Date.now() - hit.savedAt < 15 * 60 * 1000) {
      return hit.feed;
    }
    const feed = detail.mediaKey.startsWith('bangumi:')
      ? await this.loadAnimeRelatedFeed(detail, maxRecommendations)
      : await this.loadCatalogRelatedFeed(detail, maxRecommendations);
    if (feed.seriesItems.length > 0 || feed.recommendations.length > 0) {
      if (this.relatedCache.size >= 48) {
        const oldestKey = this.relatedCache.keys().next().value as string | undefined;
        if (oldestKey) {
          this.relatedCache.delete(oldestKey);
        }
      }
      this.relatedCache.set(cacheKey, { feed: feed, savedAt: Date.now() });
    }
    return feed;
  }

  private async loadAnimeRelatedFeed(detail: CatalogDetail, maxRecommendations: number): Promise<RelatedContentFeed> {
    const subjectId = Number(detail.mediaKey.slice('bangumi:'.length)) || 0;
    if (subjectId <= 0) {
      return { seriesItems: [], recommendations: [] };
    }
    const animeHeaders: Record<string, string> = {
      'User-Agent': 'Aiyifan/1.0 (HarmonyOS; Anime exploration)',
      'Accept': 'application/json'
    };
    const seriesTask = this.get('https://api.animeko.org/v2/subjects/' + String(subjectId) + '/related-subjects', animeHeaders)
      .then((raw: string) => parseAnimekoRelatedSubjects(raw, subjectId))
      .catch(async (): Promise<RelatedVideoItem[]> => {
        try {
          const bgm = await this.get('https://api.bgm.tv/v0/subjects/' + String(subjectId) + '/subjects', animeHeaders);
          return parseBangumiRelatedSubjects(bgm, subjectId);
        } catch (_) {
          return [];
        }
      });

    const recsTask = this.get(
      'https://api.animeko.org/v2/subjects/' + String(subjectId) + '/recommendations?limit=' + String(Math.max(18, maxRecommendations + 6)),
      animeHeaders
    )
      .then((raw: string) => parseAnimekoRecommendations(raw, subjectId))
      .catch((): RelatedVideoItem[] => []);

    const results = await Promise.all([seriesTask, recsTask]);
    const seriesItems = results[0].slice(0, 16);
    const excluded: Set<string> = new Set<string>([detail.mediaKey]);
    seriesItems.forEach((s: RelatedVideoItem) => excluded.add(s.mediaKey));
    const recommendations = results[1]
      .filter((item: RelatedVideoItem) => !excluded.has(item.mediaKey))
      .slice(0, maxRecommendations);
    return { seriesItems: seriesItems, recommendations: recommendations };
  }

  private async loadCatalogRelatedFeed(detail: CatalogDetail, maxRecommendations: number): Promise<RelatedContentFeed> {
    const base = await this.resolveBase();
    const stem = extractSeriesStem(detail.title);
    const creators = extractPrimaryCreators(detail.director, detail.actor, 2);

    const stemTask: Promise<RelatedVideoItem[]> = stem
      ? this.postForm(base + 'api/List/GetTitleGetData', 'SearchCriteria', stem)
        .then((raw: string) => parseCatalogCandidateList(raw))
        .catch((): RelatedVideoItem[] => [])
      : Promise.resolve([]);

    const creatorTask: Promise<RelatedVideoItem[]> = creators.length > 0
      ? this.postForm(base + 'api/List/GetTitleGetData', 'SearchCriteria', creators[0])
        .then((raw: string) => parseCatalogCandidateList(raw))
        .catch((): RelatedVideoItem[] => [])
      : Promise.resolve([]);

    const tagTask: Promise<RelatedVideoItem[]> = this.fetchChannelTagCandidates(base, detail);
    const fallbackTask: Promise<RelatedVideoItem[]> = this.fetchFallbackCandidates(base, detail);

    const groups = await Promise.all([stemTask, creatorTask, tagTask, fallbackTask]);
    return buildCatalogRelatedFeed(
      detail,
      {
        stemHits: groups[0],
        creatorHits: groups[1],
        tagHits: groups[2],
        fallbackHits: groups[3]
      },
      {
        matchRelation: matchSeriesRelation,
        priorityOf: relationPriority,
        extractCreators: (director: string | undefined, actor: string | undefined): string[] =>
          extractPrimaryCreators(director, actor, 2)
      },
      maxRecommendations
    );
  }

  private async ensureChannels(base: string): Promise<NavigationChannelItem[]> {
    if (this.cachedChannels.length > 0 && Date.now() - this.channelsSavedAt < 5 * 60 * 1000) {
      return this.cachedChannels;
    }
    try {
      const raw = await this.postJson(base + 'api/Home/GetChannelNavigation', '{}');
      const parsed = parseChannelNavigation(raw);
      if (parsed.length > 0) {
        this.cachedChannels = parsed;
        this.channelsSavedAt = Date.now();
      }
      return parsed;
    } catch (_) {
      return this.cachedChannels;
    }
  }

  private async fetchChannelTagCandidates(base: string, detail: CatalogDetail): Promise<RelatedVideoItem[]> {
    const channels = await this.ensureChannels(base);
    const channelId = resolveCatalogChannelId(detail);
    const channel = channels.find((c: NavigationChannelItem) => c.id === channelId);
    if (!channel) {
      return [];
    }
    try {
      const body = buildConditionFilterPayload(channel, detail.genres || [], detail.region, 24);
      const raw = await this.postJson(base + 'api/List/GetConditionFilterData', body);
      return parseCatalogCandidateList(raw);
    } catch (_) {
      return [];
    }
  }

  private async fetchFallbackCandidates(base: string, detail: CatalogDetail): Promise<RelatedVideoItem[]> {
    const channelId = resolveCatalogChannelId(detail);
    if (channelId === '8') {
      try {
        const raw = await this.postJson(base + 'api/Home/GetRelativeVideos', JSON.stringify({ page: '1', size: '24', titleid: '8' }));
        return parseCatalogCandidateList(raw);
      } catch (_) {
        return [];
      }
    }
    if (this.cachedSections.length > 0) {
      return flattenHomeSections(this.cachedSections);
    }
    try {
      const sections = await this.load();
      return flattenHomeSections(sections);
    } catch (_) {
      return [];
    }
  }
}

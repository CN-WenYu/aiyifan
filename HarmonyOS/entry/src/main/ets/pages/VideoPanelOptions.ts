import type { CatalogEpisode } from '../common/network/VideoCatalog';
import { formatTime } from '../common/theme/CapsuleTheme';

export type ActiveVideoPanel = 'none' | 'episodes' | 'download' | 'menu' | 'speed' | 'resolution' | 'skip';

export interface PanelOptionItem {
  id: string;
  label: string;
  subtitle?: string;
  selected: boolean;
}

export interface PanelBuildContext {
  panel: ActiveVideoPanel;
  totalEpisodes: number;
  orderedEpisodes: CatalogEpisode[];
  selectedKey: string;
  speedLabel: string;
  activeResolution: string;
  skipIntroSec: number;
  skipOutroSec: number;
  currentTime: number;
  audioOnlyMode: boolean;
  reverseEpisodes: boolean;
}

export function formatSkipSummary(skipIntroSec: number, skipOutroSec: number): string {
  if (skipIntroSec > 0 && skipOutroSec > 0) {
    return '片头 ' + String(skipIntroSec) + 's · 片尾 ' + String(skipOutroSec) + 's';
  }
  if (skipIntroSec > 0) {
    return '片头 ' + String(skipIntroSec) + 's';
  }
  if (skipOutroSec > 0) {
    return '片尾 ' + String(skipOutroSec) + 's';
  }
  return '未开启';
}

export function resolveVideoPanelTitle(panel: ActiveVideoPanel, totalEpisodes: number): string {
  if (panel === 'episodes') return '全部选集（' + String(totalEpisodes) + '）';
  if (panel === 'download') return '离线缓存选集';
  if (panel === 'speed') return '播放倍速';
  if (panel === 'resolution') return '清晰度';
  if (panel === 'skip') return '手动设置跳过片头片尾';
  return '播放菜单';
}

export function buildVideoPanelOptions(ctx: PanelBuildContext): PanelOptionItem[] {
  if (ctx.panel === 'episodes' || ctx.panel === 'download') {
    return ctx.orderedEpisodes.map((ep: CatalogEpisode): PanelOptionItem => ({
      id: ep.episodeKey,
      label: ep.title,
      selected: ep.episodeKey === ctx.selectedKey
    }));
  }
  if (ctx.panel === 'speed') {
    return ['0.75x', '1.0x', '1.25x', '1.75x', '2.0x'].map((s: string): PanelOptionItem => ({
      id: s,
      label: s,
      selected: ctx.speedLabel === s
    }));
  }
  if (ctx.panel === 'resolution') {
    return ['1080P', '720P', '480P'].map((r: string): PanelOptionItem => ({
      id: r,
      label: r,
      selected: ctx.activeResolution === r
    }));
  }
  if (ctx.panel === 'skip') {
    return [
      { id: 'intro_0', label: '关闭片头跳过', selected: ctx.skipIntroSec === 0 },
      { id: 'intro_90', label: '跳过片头 90s', selected: ctx.skipIntroSec === 90 },
      { id: 'intro_now', label: '以当前进度为片头', subtitle: formatTime(ctx.currentTime), selected: false },
      { id: 'outro_60', label: '跳过片尾 60s', selected: ctx.skipOutroSec === 60 }
    ];
  }
  return [
    { id: 'open_speed', label: '播放倍速', subtitle: ctx.speedLabel, selected: false },
    {
      id: 'open_skip',
      label: '跳过片头片尾',
      subtitle: formatSkipSummary(ctx.skipIntroSec, ctx.skipOutroSec),
      selected: ctx.skipIntroSec > 0 || ctx.skipOutroSec > 0
    },
    {
      id: 'toggle_audio',
      label: ctx.audioOnlyMode ? '切回视频画面' : '切换听视频',
      subtitle: ctx.audioOnlyMode ? '音频模式中' : '省电聆听',
      selected: ctx.audioOnlyMode
    },
    {
      id: 'toggle_order',
      label: ctx.reverseEpisodes ? '选集切回正序' : '选集倒序排列',
      selected: ctx.reverseEpisodes
    }
  ];
}

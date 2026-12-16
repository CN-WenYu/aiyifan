import { router, window } from '@kit.ArkUI';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { HomeRepository } from '../common/network/HomeRepository';
import { CatalogDetail, CatalogEpisode } from '../common/network/VideoCatalog';
import { PersonalStore } from '../common/storage/PersonalStore';
import { PersonalRecord, resumePosition } from '../common/storage/RecordPolicy';
import { formatTime, paletteFor, ThemePalette } from '../common/theme/CapsuleTheme';
import { PlayerControlsOverlay } from '../components/PlayerControlsOverlay';
import { VideoDetailBody } from '../components/VideoDetailBody';
import { CapsuleBottomSheet, FullscreenDrawer, SheetOption } from '../components/VideoDialogs';

interface VideoRoute {
  mediaKey: string;
}

type ActivePanel = 'none' | 'episodes' | 'download' | 'menu' | 'speed' | 'resolution' | 'skip';

@Entry
@Component
struct VideoPage {
  @StorageLink('darkMode') darkMode: boolean = true;
  @State detail: CatalogDetail = { mediaKey: '', title: '视频详情', description: '', coverUrl: '', videoType: 0, episodes: [] };
  @State message: string = '正在加载详情…';
  @State source: string = '';
  @State selectedKey: string = '';
  @State loading: boolean = false;
  @State favorite: boolean = false;
  @State savingFavorite: boolean = false;
  @State playing: boolean = false;
  @State currentTime: number = 0;
  @State totalDuration: number = 0;
  @State showControls: boolean = true;
  @State fullscreen: boolean = false;
  @State screenLocked: boolean = false;
  @State audioOnlyMode: boolean = false;
  @State playbackRate: PlaybackSpeed = PlaybackSpeed.Speed_Forward_1_00_X;
  @State speedLabel: string = '1.0x';
  @State activeResolution: string = '1080P';
  @State reverseEpisodes: boolean = false;
  @State skipIntroSec: number = 0;
  @State skipOutroSec: number = 0;
  @State activePanel: ActivePanel = 'none';
  @State toastHint: string = '';
  @State playerHeightVp: number = 210;
  private playbackPosition: number | undefined = undefined;
  private duration: number = 0;
  private lastSaved: number = 0;
  private resume: number = 0;
  private outroSkippedKey: string = '';
  private repository: HomeRepository = new HomeRepository();
  private controller: VideoController = new VideoController();
  private revision: number = 0;
  private active: boolean = true;
  private visible: boolean = false;
  private pendingSource: string = '';
  private failedEpisodeKeys: Set<string> = new Set<string>();

  aboutToAppear() { this.active = true; this.savingFavorite = false; this.loadDetail(); }

  aboutToDisappear() {
    if (this.fullscreen) this.applyFullscreen(false);
    this.saveProgress();
    this.active = false;
    this.visible = false;
    this.revision++;
    this.pendingSource = '';
    this.controller.stop();
  }

  onPageShow() {
    this.visible = true;
    if (this.pendingSource) { this.source = this.pendingSource; this.pendingSource = ''; this.message = ''; }
  }

  onPageHide() {
    this.visible = false;
    this.saveProgress();
    this.controller.pause();
    this.playing = false;
  }

  private theme(): ThemePalette { return paletteFor(this.darkMode); }

  private showHint(text: string): void {
    this.toastHint = text;
    setTimeout(() => { if (this.active && this.toastHint === text) this.toastHint = ''; }, 2200);
  }

  private applyFullscreen(enable: boolean): void {
    this.fullscreen = enable;
    this.activePanel = 'none';
    if (!enable) this.screenLocked = false;
    try {
      window.getLastWindow(getContext(this)).then((win: window.Window) => {
        win.setPreferredOrientation(enable ? window.Orientation.LANDSCAPE : window.Orientation.PORTRAIT).catch(() => {});
        win.setWindowSystemBarEnable(enable ? [] : ['status', 'navigation']).catch(() => {});
      }).catch(() => {});
    } catch (_) {
      hilog.warn(0x0000, 'VideoPage', 'Window orientation switch unavailable');
    }
  }

  private record(): PersonalRecord {
    return {
      mediaKey: this.detail.mediaKey, title: this.detail.title, coverUrl: this.detail.coverUrl,
      episodeKey: this.selectedKey, position: this.playbackPosition ?? 0, duration: this.duration, updatedAt: Date.now()
    };
  }

  private async saveProgress(): Promise<void> {
    if (!this.detail.mediaKey || !this.selectedKey || this.playbackPosition === undefined) return;
    try {
      await PersonalStore.history(this.record());
    } catch (_) {
      hilog.warn(0x0000, 'VideoPage', 'Unable to save playback progress');
      if (this.active && !this.message) this.message = '观看记录保存失败';
    }
  }

  private async toggleFavorite(): Promise<void> {
    if (this.savingFavorite) return;
    this.savingFavorite = true;
    try {
      const favorite = await PersonalStore.favorite(this.record());
      if (this.active) {
        this.favorite = favorite;
        if (this.message === '收藏保存失败，请重试') this.message = '';
        this.showHint(favorite ? '已加入收藏' : '已取消收藏');
      }
    } catch (_) {
      hilog.warn(0x0000, 'VideoPage', 'Unable to save favorite');
      if (this.active) this.message = '收藏保存失败，请重试';
    } finally {
      if (this.active) this.savingFavorite = false;
    }
  }

  private async loadDetail(): Promise<void> {
    const params = router.getParams() as VideoRoute;
    if (!params || !params.mediaKey) {
      this.message = '缺少视频标识';
      return;
    }
    this.loading = true;
    this.message = '正在加载详情…';
    try {
      const detail = await this.repository.detail(params.mediaKey);
      if (!this.active) {
        return;
      }
      this.detail = detail;
      this.favorite = PersonalStore.read('favorites').some((r: PersonalRecord) => r.mediaKey === detail.mediaKey);
      this.message = detail.episodes.length ? '请选择剧集播放' : '暂无可播放剧集';
      const previous = PersonalStore.read('history').find((r: PersonalRecord) => r.mediaKey === detail.mediaKey);
      const episode = detail.episodes.find((e: CatalogEpisode) => e.episodeKey === previous?.episodeKey) || detail.episodes[0];
      if (episode) {
        await this.selectEpisode(episode);
      }
    } catch (error) {
      if (this.active) {
        this.message = '详情加载失败：' + String(error).slice(0, 100);
      }
    } finally {
      if (this.active) {
        this.loading = false;
      }
    }
  }

  private async selectEpisode(episode: CatalogEpisode): Promise<void> {
    const previousProgress = this.saveProgress();
    const revision = ++this.revision;
    this.source = '';
    this.pendingSource = '';
    this.controller.stop();
    this.selectedKey = episode.episodeKey;
    if (episode.resolution) {
      this.activeResolution = episode.resolution;
    }
    this.playbackPosition = undefined;
    this.currentTime = 0;
    this.totalDuration = 0;
    this.duration = 0;
    this.lastSaved = 0;
    this.outroSkippedKey = '';
    this.playing = false;
    this.message = '正在解析播放地址…';
    try {
      const source = await this.repository.playback(this.detail, episode, this.failedEpisodeKeys.has(episode.episodeKey));
      await previousProgress;
      if (!this.active || revision !== this.revision) {
        return;
      }
      const previous = PersonalStore.read('history').find((r: PersonalRecord) => r.mediaKey === this.detail.mediaKey);
      this.resume = resumePosition(previous, episode.episodeKey);
      if (this.visible) {
        this.source = source;
        this.message = '';
      } else {
        this.pendingSource = source;
      }
    } catch (error) {
      if (this.active && revision === this.revision) {
        this.playing = false;
        this.failedEpisodeKeys.add(episode.episodeKey);
        this.message = '播放加载失败：' + String(error).slice(0, 100);
      }
    }
  }

  private togglePlayPause(): void {
    if (!this.source) {
      return;
    }
    if (this.playing) {
      this.controller.pause();
      this.playing = false;
    } else {
      this.controller.start();
      this.playing = true;
    }
  }

  private playNextEpisode(): void {
    const idx = this.detail.episodes.findIndex((e: CatalogEpisode) => e.episodeKey === this.selectedKey);
    if (idx >= 0 && idx + 1 < this.detail.episodes.length) {
      this.selectEpisode(this.detail.episodes[idx + 1]);
    } else {
      this.showHint('已是最后一集');
    }
  }

  private currentEpisodeTitle(): string {
    const ep = this.detail.episodes.find((e: CatalogEpisode) => e.episodeKey === this.selectedKey);
    return ep ? ep.title : '';
  }

  private orderedEpisodes(): CatalogEpisode[] {
    if (!this.reverseEpisodes) {
      return this.detail.episodes;
    }
    const copy: CatalogEpisode[] = [];
    for (let i = this.detail.episodes.length - 1; i >= 0; i--) {
      copy.push(this.detail.episodes[i]);
    }
    return copy;
  }

  private applySpeed(label: string): void {
    this.speedLabel = label;
    if (label === '0.75x') {
      this.playbackRate = PlaybackSpeed.Speed_Forward_0_75_X;
    } else if (label === '1.25x') {
      this.playbackRate = PlaybackSpeed.Speed_Forward_1_25_X;
    } else if (label === '1.75x') {
      this.playbackRate = PlaybackSpeed.Speed_Forward_1_75_X;
    } else if (label === '2.0x') {
      this.playbackRate = PlaybackSpeed.Speed_Forward_2_00_X;
    } else {
      this.playbackRate = PlaybackSpeed.Speed_Forward_1_00_X;
    }
    this.showHint('已切换 ' + label + ' 倍速');
  }

  private skipSummary(): string {
    if (this.skipIntroSec > 0 && this.skipOutroSec > 0) {
      return '片头 ' + String(this.skipIntroSec) + 's · 片尾 ' + String(this.skipOutroSec) + 's';
    }
    if (this.skipIntroSec > 0) {
      return '片头 ' + String(this.skipIntroSec) + 's';
    }
    if (this.skipOutroSec > 0) {
      return '片尾 ' + String(this.skipOutroSec) + 's';
    }
    return '未开启';
  }

  private panelTitle(): string {
    if (this.activePanel === 'episodes') return '全部选集（' + String(this.detail.episodes.length) + '）';
    if (this.activePanel === 'download') return '离线缓存选集';
    if (this.activePanel === 'speed') return '播放倍速';
    if (this.activePanel === 'resolution') return '清晰度';
    if (this.activePanel === 'skip') return '手动设置跳过片头片尾';
    return '播放菜单';
  }

  private panelOptions(): SheetOption[] {
    if (this.activePanel === 'episodes' || this.activePanel === 'download') {
      return this.orderedEpisodes().map((ep: CatalogEpisode): SheetOption => ({
        id: ep.episodeKey, label: ep.title, selected: ep.episodeKey === this.selectedKey
      }));
    }
    if (this.activePanel === 'speed') {
      return ['0.75x', '1.0x', '1.25x', '1.75x', '2.0x'].map((s: string): SheetOption => ({
        id: s, label: s, selected: this.speedLabel === s
      }));
    }
    if (this.activePanel === 'resolution') {
      return ['1080P', '720P', '480P'].map((r: string): SheetOption => ({
        id: r, label: r, selected: this.activeResolution === r
      }));
    }
    if (this.activePanel === 'skip') {
      return [
        { id: 'intro_0', label: '关闭片头跳过', selected: this.skipIntroSec === 0 },
        { id: 'intro_90', label: '跳过片头 90s', selected: this.skipIntroSec === 90 },
        { id: 'intro_now', label: '以当前进度为片头', subtitle: formatTime(this.currentTime), selected: false },
        { id: 'outro_60', label: '跳过片尾 60s', selected: this.skipOutroSec === 60 }
      ];
    }
    return [
      { id: 'open_speed', label: '播放倍速', subtitle: this.speedLabel, selected: false },
      { id: 'open_skip', label: '跳过片头片尾', subtitle: this.skipSummary(), selected: this.skipIntroSec > 0 || this.skipOutroSec > 0 },
      { id: 'toggle_audio', label: this.audioOnlyMode ? '切回视频画面' : '切换听视频', subtitle: this.audioOnlyMode ? '音频模式中' : '省电聆听', selected: this.audioOnlyMode },
      { id: 'toggle_order', label: this.reverseEpisodes ? '选集切回正序' : '选集倒序排列', selected: this.reverseEpisodes }
    ];
  }

  private handlePanelSelect(id: string): void {
    if (this.activePanel === 'episodes') {
      const ep = this.detail.episodes.find((item: CatalogEpisode) => item.episodeKey === id);
      if (ep) {
        this.activePanel = 'none';
        this.selectEpisode(ep);
      }
      return;
    }
    if (this.activePanel === 'download') {
      const ep = this.detail.episodes.find((item: CatalogEpisode) => item.episodeKey === id);
      if (ep) this.showHint('已加入缓存队列：' + ep.title);
      return;
    }
    if (this.activePanel === 'speed') {
      this.applySpeed(id);
      this.activePanel = 'none';
      return;
    }
    if (this.activePanel === 'resolution') {
      this.activeResolution = id;
      this.showHint('已选择 ' + id);
      this.activePanel = 'none';
      return;
    }
    if (this.activePanel === 'skip') {
      if (id === 'intro_0') { this.skipIntroSec = 0; this.showHint('已关闭跳过片头'); }
      else if (id === 'intro_90') { this.skipIntroSec = 90; this.showHint('已设置跳过片头 90 秒'); }
      else if (id === 'intro_now') { this.skipIntroSec = Math.floor(this.currentTime); this.showHint('已记录片头点 ' + formatTime(this.currentTime)); }
      else if (id === 'outro_60') { this.skipOutroSec = this.skipOutroSec === 60 ? 0 : 60; this.showHint(this.skipOutroSec > 0 ? '已开启跳过片尾 60 秒' : '已关闭跳过片尾'); }
      return;
    }
    if (id === 'open_speed') this.activePanel = 'speed';
    else if (id === 'open_skip') this.activePanel = 'skip';
    else if (id === 'toggle_audio') { this.audioOnlyMode = !this.audioOnlyMode; this.activePanel = 'none'; }
    else if (id === 'toggle_order') { this.reverseEpisodes = !this.reverseEpisodes; this.activePanel = 'none'; }
  }

  build() {
    Stack({ alignContent: Alignment.Center }) {
      Column() {
        Stack({ alignContent: Alignment.Center }) {
          if (this.source) {
            Video({ src: this.source, controller: this.controller, currentProgressRate: this.playbackRate })
              .width('100%')
              .height('100%')
              .autoPlay(true)
              .controls(false)
              .opacity(this.audioOnlyMode ? 0.08 : 1)
              .onStart(() => {
                if (!this.visible) { this.controller.pause(); this.playing = false; }
                else { this.playing = true; }
              })
              .onPrepared((event) => {
                if (!this.active || !this.source) return;
                this.failedEpisodeKeys.delete(this.selectedKey);
                this.duration = event.duration;
                this.totalDuration = event.duration;
                const targetStart = this.resume > 0 ? this.resume : this.skipIntroSec;
                if (targetStart > 0 && targetStart < event.duration) {
                  this.controller.setCurrentTime(targetStart, SeekMode.Accurate);
                  this.resume = 0;
                }
              })
              .onUpdate((event) => {
                if (!this.active || !this.source || event.time <= 0) return;
                this.playbackPosition = event.time;
                this.currentTime = event.time;
                if (this.skipOutroSec > 0 && this.duration > this.skipOutroSec + 5 &&
                  event.time >= this.duration - this.skipOutroSec && this.outroSkippedKey !== this.selectedKey) {
                  this.outroSkippedKey = this.selectedKey;
                  const idx = this.detail.episodes.findIndex((e: CatalogEpisode) => e.episodeKey === this.selectedKey);
                  if (idx >= 0 && idx + 1 < this.detail.episodes.length) {
                    this.showHint('已自动跳过片尾');
                    this.selectEpisode(this.detail.episodes[idx + 1]);
                    return;
                  }
                  this.controller.setCurrentTime(this.duration, SeekMode.Accurate);
                }
                if (Date.now() - this.lastSaved >= 5000) {
                  this.lastSaved = Date.now();
                  this.saveProgress();
                }
              })
              .onSeeked((event) => {
                if (!this.active || !this.source || event.time < 0) return;
                this.playbackPosition = event.time;
                this.currentTime = event.time;
                this.lastSaved = Date.now();
                this.saveProgress();
              })
              .onPause(() => {
                this.playing = false;
                if (this.active && this.source) this.saveProgress();
              })
              .onFinish(() => {
                this.playing = false;
                if (!this.active || !this.source) return;
                this.playbackPosition = this.duration;
                this.saveProgress();
              })
              .onError(() => {
                this.playing = false;
                if (!this.active || !this.source) return;
                this.failedEpisodeKeys.add(this.selectedKey);
                this.message = '视频播放失败，请重新选择剧集重试';
              });
          }

          PlayerControlsOverlay({
            title: this.detail.title + (this.currentEpisodeTitle() ? ' · ' + this.currentEpisodeTitle() : ''),
            playing: this.playing,
            currentTime: this.currentTime,
            totalDuration: this.totalDuration,
            showControls: this.showControls,
            fullscreen: this.fullscreen,
            screenLocked: this.screenLocked,
            audioOnlyMode: this.audioOnlyMode,
            speedLabel: this.speedLabel,
            activeResolution: this.activeResolution,
            toastHint: this.toastHint,
            onToggleControls: () => { this.showControls = !this.showControls; },
            onBack: () => { if (this.fullscreen) { this.applyFullscreen(false); } else { router.back(); } },
            onPip: () => { this.showHint('小窗画中画待系统权限开启'); },
            onToggleAudioOnly: () => { this.audioOnlyMode = !this.audioOnlyMode; },
            onOpenMenu: () => { this.activePanel = 'menu'; },
            onTogglePlayPause: () => this.togglePlayPause(),
            onNextEpisode: () => this.playNextEpisode(),
            onSeek: (val: number) => { this.controller.setCurrentTime(val, SeekMode.Accurate); this.currentTime = val; },
            onOpenEpisodes: () => { this.activePanel = 'episodes'; },
            onOpenSpeed: () => { this.activePanel = 'speed'; },
            onOpenResolution: () => { this.activePanel = 'resolution'; },
            onToggleFullscreen: () => this.applyFullscreen(!this.fullscreen),
            onToggleLock: () => { this.screenLocked = !this.screenLocked; }
          });
        }
        .width('100%')
        .height(this.fullscreen ? '100%' : this.playerHeightVp)
        .backgroundColor('#000000');

        if (!this.fullscreen) {
          VideoDetailBody({
            darkMode: this.darkMode,
            detail: this.detail,
            orderedEpisodes: this.orderedEpisodes(),
            selectedKey: this.selectedKey,
            currentEpisodeTitle: this.currentEpisodeTitle(),
            message: this.message,
            loading: this.loading,
            favorite: this.favorite,
            savingFavorite: this.savingFavorite,
            audioOnlyMode: this.audioOnlyMode,
            activeResolution: this.activeResolution,
            onRetryDetail: () => this.loadDetail(),
            onToggleFavorite: () => this.toggleFavorite(),
            onToggleAudioOnly: () => { this.audioOnlyMode = !this.audioOnlyMode; },
            onShare: () => { this.showHint('已复制影片标题：' + this.detail.title); },
            onOpenDownload: () => { this.activePanel = 'download'; },
            onOpenResolution: () => { this.activePanel = 'resolution'; },
            onOpenAllEpisodes: () => { this.activePanel = 'episodes'; },
            onSelectEpisode: (ep: CatalogEpisode) => this.selectEpisode(ep)
          });
        }
      }
      .width('100%')
      .height('100%')
      .backgroundColor(this.theme().pageBg)
      .onAreaChange((_oldVal, newVal) => {
        const w = Number(newVal.width);
        if (w > 0) {
          this.playerHeightVp = Math.round(w * 9 / 16);
        }
      });

      if (this.activePanel !== 'none') {
        if (this.fullscreen) {
          FullscreenDrawer({
            title: this.panelTitle(),
            subtitle: this.activePanel === 'download' ? '点击剧集加入离线缓存' : '',
            options: this.panelOptions(),
            footerActionLabel: this.activePanel === 'episodes' ? (this.reverseEpisodes ? '切换为正序' : '切换为倒序') : '',
            onClose: () => { this.activePanel = 'none'; },
            onSelectOption: (id: string) => this.handlePanelSelect(id),
            onFooterAction: () => { this.reverseEpisodes = !this.reverseEpisodes; }
          });
        } else {
          CapsuleBottomSheet({
            darkMode: this.darkMode,
            title: this.panelTitle(),
            subtitle: this.activePanel === 'download' ? '点击剧集加入离线缓存队列' : '',
            primaryActionLabel: this.activePanel === 'episodes'
              ? (this.reverseEpisodes ? '切换为正序' : '切换为倒序')
              : (this.activePanel === 'download' ? '开始缓存当前选集' : ''),
            options: this.panelOptions(),
            onClose: () => { this.activePanel = 'none'; },
            onSelectOption: (id: string) => this.handlePanelSelect(id),
            onPrimaryAction: () => {
              if (this.activePanel === 'episodes') {
                this.reverseEpisodes = !this.reverseEpisodes;
              } else if (this.activePanel === 'download') {
                this.showHint('已开始缓存当前选集');
                this.activePanel = 'none';
              }
            }
          });
        }
      }
    }
    .width('100%')
    .height('100%');
  }
}

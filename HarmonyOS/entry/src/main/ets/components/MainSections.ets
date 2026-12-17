import { HomeVideo } from '../common/network/HomeCatalog';
import { paletteFor, RADIUS, SPACE, ThemePalette } from '../common/theme/CapsuleTheme';
import { PosterVideoCard } from './VideoCards';

@Component
export struct HeroSpotlightCard {
  @Prop darkMode: boolean = true;
  @Prop sectionName: string = '';
  @Prop @Watch('onItemsChanged') items: HomeVideo[] = [];
  @State activeIndex: number = 0;
  private lastFirstKey: string = '';
  onSelect: (mediaKey: string) => void = () => {};

  private theme(): ThemePalette {
    return paletteFor(this.darkMode);
  }

  private visibleItems(): HomeVideo[] {
    return this.items.slice(0, 5);
  }

  private onItemsChanged(): void {
    const list = this.visibleItems();
    const firstKey = list.length > 0 ? list[0].mediaKey : '';
    if (list.length === 0 || firstKey !== this.lastFirstKey || this.activeIndex >= list.length) {
      this.activeIndex = 0;
    }
    this.lastFirstKey = firstKey;
  }

  private safeIndex(): number {
    const len = this.visibleItems().length;
    return len > 0 && this.activeIndex >= 0 && this.activeIndex < len ? this.activeIndex : 0;
  }

  private currentVideo(): HomeVideo | undefined {
    const list = this.visibleItems();
    return list.length > 0 ? list[this.safeIndex()] : undefined;
  }

  private videoAt(offset: number): HomeVideo | undefined {
    const list = this.visibleItems();
    if (list.length === 0) {
      return undefined;
    }
    const len = list.length;
    const idx = ((this.safeIndex() + offset) % len + len) % len;
    return list[idx];
  }

  private badgeText(): string {
    return this.currentVideo()?.updateStatus || this.sectionName || '精选';
  }

  private subtitleText(): string {
    const badge = this.badgeText();
    return this.sectionName && this.sectionName !== badge ? this.sectionName : '';
  }

  private auraColor(): string {
    const palette = ['#38FF7A1A', '#383B82F6', '#388B5CF6', '#3810B981', '#38F59E0B'];
    return palette[this.safeIndex() % palette.length];
  }

  private stepPage(delta: number): void {
    const list = this.visibleItems();
    if (list.length <= 1) {
      return;
    }
    const len = list.length;
    this.activeIndex = ((this.safeIndex() + delta) % len + len) % len;
  }

  build() {
    if (this.visibleItems().length > 0) {
      Column({ space: SPACE.sm }) {
        Stack({ alignContent: Alignment.Center }) {
          if (this.visibleItems().length > 1 && this.videoAt(-1)?.coverUrl) {
            Image(this.videoAt(-1)!.coverUrl)
              .width('78%')
              .constraintSize({ minWidth: 236, maxWidth: 460 })
              .height(200)
              .objectFit(ImageFit.Cover)
              .borderRadius(20)
              .border({ width: 1, color: '#29FFFFFF' })
              .opacity(0.72)
              .scale({ x: 0.84, y: 0.84 })
              .rotate({ y: 1, angle: 20 })
              .translate({ x: -54, y: 3 })
              .animation({ duration: 420, curve: Curve.EaseOut })
              .onClick(() => this.stepPage(-1));
          }

          if (this.visibleItems().length > 1 && this.videoAt(1)?.coverUrl) {
            Image(this.videoAt(1)!.coverUrl)
              .width('78%')
              .constraintSize({ minWidth: 236, maxWidth: 460 })
              .height(200)
              .objectFit(ImageFit.Cover)
              .borderRadius(20)
              .border({ width: 1, color: '#29FFFFFF' })
              .opacity(0.72)
              .scale({ x: 0.84, y: 0.84 })
              .rotate({ y: 1, angle: -20 })
              .translate({ x: 54, y: 3 })
              .animation({ duration: 420, curve: Curve.EaseOut })
              .onClick(() => this.stepPage(1));
          }

          Stack({ alignContent: Alignment.BottomStart }) {
            if (this.currentVideo()?.coverUrl) {
              Image(this.currentVideo()!.coverUrl)
                .width('100%')
                .height(200)
                .objectFit(ImageFit.Cover)
                .backgroundColor(this.theme().surface2);
            } else {
              Row()
                .width('100%')
                .height(200)
                .backgroundColor(this.theme().surface2);
            }

            Column()
              .width('100%')
              .height(200)
              .linearGradient({
                direction: GradientDirection.Bottom,
                colors: [
                  ['#38000000', 0.0],
                  ['#00000000', 0.28],
                  ['#66000000', 0.56],
                  ['#E6000000', 1.0]
                ]
              });

            Row() {
              Text(this.badgeText())
                .fontSize(10)
                .fontWeight(FontWeight.Bold)
                .fontColor('#FFFFFF')
                .maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
                .constraintSize({ maxWidth: 140 })
                .padding({ left: 8, right: 8, top: 3, bottom: 3 })
                .borderRadius(RADIUS.pill)
                .backgroundColor(this.theme().accent);
            }
            .width('100%')
            .padding({ left: 13, right: 13, top: 11 })
            .position({ x: 0, y: 0 });

            Row() {
              Column({ space: 2 }) {
                Text(this.currentVideo()?.title || '精选推荐')
                  .fontSize(17)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#FFFFFF')
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })
                  .textShadow({ radius: 6, color: '#73000000', offsetX: 0, offsetY: 2 });

                if (this.subtitleText().length > 0) {
                  Text(this.subtitleText())
                    .fontSize(11.5)
                    .fontColor('#D1FFFFFF')
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis });
                }
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Start)
              .margin({ right: 10 });

              Text('▶')
                .fontSize(12)
                .fontColor('#FFFFFF')
                .width(34)
                .height(34)
                .textAlign(TextAlign.Center)
                .borderRadius(RADIUS.pill)
                .backgroundColor(this.theme().accent);
            }
            .width('100%')
            .alignItems(VerticalAlign.Bottom)
            .padding({ left: 13, right: 13, bottom: 12 });
          }
          .width('78%')
          .constraintSize({ minWidth: 236, maxWidth: 460 })
          .height(200)
          .borderRadius(20)
          .border({ width: 1, color: '#29FFFFFF' })
          .clip(true)
          .shadow({ radius: 26, color: '#59000000', offsetX: 0, offsetY: 12 })
          .animation({ duration: 420, curve: Curve.EaseOut })
          .onClick(() => {
            const current = this.currentVideo();
            if (current) {
              this.onSelect(current.mediaKey);
            }
          });
        }
        .width('100%')
        .height(212)
        .clip(false);

        Row({ space: 5 }) {
          ForEach(this.visibleItems(), (item: HomeVideo, index: number) => {
            Row()
              .width(this.safeIndex() === index ? 18 : 6)
              .height(6)
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.safeIndex() === index ? this.theme().accent : this.theme().surface2)
              .animation({ duration: 240, curve: Curve.EaseOut })
              .onClick(() => {
                this.activeIndex = index;
              });
          }, (item: HomeVideo) => item.mediaKey);
        }
        .width('100%')
        .justifyContent(FlexAlign.Center);
      }
      .width('100%')
      .padding({ top: 8, bottom: 8 })
      .clip(false)
      .radialGradient({
        center: ['50%', '44%'],
        radius: '68%',
        colors: [[this.auraColor(), 0.0], ['#00000000', 1.0]]
      })
      .gesture(
        PanGesture({ direction: PanDirection.Horizontal, distance: 12 })
          .onActionEnd((event: GestureEvent) => {
            if (Math.abs(event.offsetX) >= 24) {
              this.stepPage(event.offsetX < 0 ? 1 : -1);
            }
          })
      )
      .animation({ duration: 450, curve: Curve.EaseOut });
    }
  }
}

@Component
export struct HeroSpotlightSkeleton {
  @Prop darkMode: boolean = true;
  private dots: number[] = [0, 1, 2, 3, 4];

  private theme(): ThemePalette {
    return paletteFor(this.darkMode);
  }

  build() {
    Column({ space: SPACE.sm }) {
      Stack({ alignContent: Alignment.Center }) {
        Row()
          .width('78%')
          .constraintSize({ minWidth: 236, maxWidth: 460 })
          .height(200)
          .borderRadius(20)
          .backgroundColor(this.theme().skeletonBase)
          .border({ width: 1, color: this.theme().outline })
          .opacity(0.45)
          .scale({ x: 0.84, y: 0.84 })
          .rotate({ y: 1, angle: 20 })
          .translate({ x: -54, y: 3 });

        Row()
          .width('78%')
          .constraintSize({ minWidth: 236, maxWidth: 460 })
          .height(200)
          .borderRadius(20)
          .backgroundColor(this.theme().skeletonBase)
          .border({ width: 1, color: this.theme().outline })
          .opacity(0.45)
          .scale({ x: 0.84, y: 0.84 })
          .rotate({ y: 1, angle: -20 })
          .translate({ x: 54, y: 3 });

        Column() {
          Row() {
            Row()
              .width(52)
              .height(18)
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.theme().skeletonHighlight);
            Blank();
            Row()
              .width(44)
              .height(18)
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.theme().skeletonHighlight);
          }
          .width('100%')
          .padding({ left: 13, right: 13, top: 11 });

          Blank();

          Row() {
            Column({ space: 6 }) {
              Row()
                .width(148)
                .height(17)
                .borderRadius(6)
                .backgroundColor(this.theme().skeletonHighlight);
              Row()
                .width(96)
                .height(12)
                .borderRadius(5)
                .backgroundColor(this.theme().skeletonHighlight)
                .opacity(0.8);
            }
            .layoutWeight(1)
            .alignItems(HorizontalAlign.Start)
            .margin({ right: 10 });

            Row()
              .width(34)
              .height(34)
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.theme().skeletonHighlight);
          }
          .width('100%')
          .alignItems(VerticalAlign.Bottom)
          .padding({ left: 13, right: 13, bottom: 12 });
        }
        .width('78%')
        .constraintSize({ minWidth: 236, maxWidth: 460 })
        .height(200)
        .borderRadius(20)
        .backgroundColor(this.theme().skeletonBase)
        .border({ width: 1, color: this.theme().outline });
      }
      .width('100%')
      .height(212)
      .clip(false);

      Row({ space: 5 }) {
        ForEach(this.dots, (idx: number) => {
          Row()
            .width(idx === 0 ? 18 : 6)
            .height(6)
            .borderRadius(RADIUS.pill)
            .backgroundColor(idx === 0 ? this.theme().skeletonHighlight : this.theme().skeletonBase);
        }, (idx: number) => 'sk_dot_' + String(idx));
      }
      .width('100%')
      .justifyContent(FlexAlign.Center);
    }
    .width('100%')
    .padding({ top: 8, bottom: 8 })
    .clip(false);
  }
}

@Component
export struct SearchResultCard {
  @Prop darkMode: boolean = true;
  @Prop video: HomeVideo = { mediaKey: '', title: '', coverUrl: '', updateStatus: '' };
  onSelect: (mediaKey: string) => void = () => {};

  private theme(): ThemePalette {
    return paletteFor(this.darkMode);
  }

  build() {
    Row({ space: SPACE.md }) {
      if (this.video.coverUrl) {
        Image(this.video.coverUrl)
          .width(72)
          .height(104)
          .objectFit(ImageFit.Cover)
          .borderRadius(RADIUS.md)
          .backgroundColor(this.theme().surface2);
      } else {
        Column() {
          Text('影')
            .fontSize(20)
            .fontWeight(FontWeight.Bold)
            .fontColor(this.theme().textSecondary);
        }
        .width(72)
        .height(104)
        .justifyContent(FlexAlign.Center)
        .borderRadius(RADIUS.md)
        .backgroundColor(this.theme().surface2);
      }

      Column({ space: SPACE.xs }) {
        Text(this.video.title || '未命名视频')
          .fontSize(15)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.theme().textPrimary)
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .width('100%');

        if (this.video.updateStatus) {
          Text(this.video.updateStatus)
            .fontSize(12)
            .fontColor(this.theme().textSecondary)
            .maxLines(1);
        }

        Blank();

        Row() {
          Text('立即播放')
            .fontSize(12)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
            .padding({ left: 14, right: 14, top: 6, bottom: 6 })
            .borderRadius(RADIUS.pill)
            .backgroundColor(this.theme().accent);
        }
        .width('100%');
      }
      .layoutWeight(1)
      .height(104)
      .alignItems(HorizontalAlign.Start);
    }
    .width('100%')
    .padding(SPACE.cardPad)
    .borderRadius(RADIUS.lg)
    .backgroundColor(this.theme().surface)
    .border({ width: 1, color: this.theme().outline })
    .onClick(() => this.onSelect(this.video.mediaKey));
  }
}

@Component
export struct VideoPosterGrid {
  @Prop darkMode: boolean = true;
  @Prop videos: HomeVideo[] = [];
  @Prop showRank: boolean = false;
  onSelect: (mediaKey: string) => void = () => {};

  build() {
    Column({ space: SPACE.lg }) {
      ForEach(this.chunkRows(), (row: HomeVideo[], rowIndex: number) => {
        Row({ space: SPACE.md }) {
          ForEach(row, (video: HomeVideo, colIndex: number) => {
            Column() {
              PosterVideoCard({
                darkMode: this.darkMode,
                video: video,
                rankIndex: this.showRank ? rowIndex * 3 + colIndex + 1 : 0,
                onSelect: (key: string) => this.onSelect(key)
              });
            }
            .layoutWeight(1);
          }, (video: HomeVideo) => video.mediaKey);

          if (row.length < 3) {
            ForEach(this.fillerIndices(3 - row.length), (pad: number) => {
              Column().layoutWeight(1);
            }, (pad: number) => 'pad_' + String(rowIndex) + '_' + String(pad));
          }
        }
        .width('100%')
        .alignItems(VerticalAlign.Top);
      }, (row: HomeVideo[], idx: number) => 'row_' + String(idx) + '_' + (row[0]?.mediaKey || ''));
    }
    .width('100%');
  }

  private chunkRows(): HomeVideo[][] {
    const rows: HomeVideo[][] = [];
    for (let i = 0; i < this.videos.length; i += 3) {
      rows.push(this.videos.slice(i, i + 3));
    }
    return rows;
  }

  private fillerIndices(count: number): number[] {
    const items: number[] = [];
    for (let i = 0; i < count; i++) {
      items.push(i);
    }
    return items;
  }
}

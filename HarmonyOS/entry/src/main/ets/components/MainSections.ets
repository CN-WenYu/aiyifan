import { HomeVideo } from '../common/network/HomeCatalog';
import { paletteFor, RADIUS, SPACE, ThemePalette } from '../common/theme/CapsuleTheme';
import { PosterVideoCard } from './VideoCards';

@Component
export struct HeroSpotlightCard {
  @Prop darkMode: boolean = true;
  @Prop items: HomeVideo[] = [];
  @State activeIndex: number = 0;
  onSelect: (mediaKey: string) => void = () => {};

  private theme(): ThemePalette {
    return paletteFor(this.darkMode);
  }

  private currentVideo(): HomeVideo | undefined {
    if (this.items.length === 0) {
      return undefined;
    }
    const safeIndex = this.activeIndex < this.items.length ? this.activeIndex : 0;
    return this.items[safeIndex];
  }

  private videoAt(offset: number): HomeVideo | undefined {
    if (this.items.length === 0) {
      return undefined;
    }
    const len = this.items.length;
    const idx = ((this.activeIndex + offset) % len + len) % len;
    return this.items[idx];
  }

  private auraColor(): string {
    const palette = ['#38FF7A1A', '#383B82F6', '#388B5CF6', '#3810B981', '#38F59E0B'];
    return palette[this.activeIndex % palette.length];
  }

  build() {
    if (this.items.length > 0) {
      Column({ space: SPACE.sm }) {
        Stack({ alignContent: Alignment.Center }) {
          if (this.items.length > 1 && this.videoAt(-1)?.coverUrl) {
            Image(this.videoAt(-1)!.coverUrl)
              .width(204)
              .height(152)
              .objectFit(ImageFit.Cover)
              .borderRadius(RADIUS.lg)
              .opacity(0.72)
              .scale({ x: 0.83, y: 0.83 })
              .rotate({ y: 1, angle: 22 })
              .translate({ x: -96, y: 2 })
              .animation({ duration: 420, curve: Curve.EaseOut })
              .onClick(() => {
                this.activeIndex = (this.activeIndex - 1 + this.items.length) % this.items.length;
              });
          }

          if (this.items.length > 1 && this.videoAt(1)?.coverUrl) {
            Image(this.videoAt(1)!.coverUrl)
              .width(204)
              .height(152)
              .objectFit(ImageFit.Cover)
              .borderRadius(RADIUS.lg)
              .opacity(0.72)
              .scale({ x: 0.83, y: 0.83 })
              .rotate({ y: 1, angle: -22 })
              .translate({ x: 96, y: 2 })
              .animation({ duration: 420, curve: Curve.EaseOut })
              .onClick(() => {
                this.activeIndex = (this.activeIndex + 1) % this.items.length;
              });
          }

          Stack({ alignContent: Alignment.BottomEnd }) {
            if (this.currentVideo()?.coverUrl) {
              Image(this.currentVideo()!.coverUrl)
                .width(214)
                .height(162)
                .objectFit(ImageFit.Cover)
                .borderRadius(RADIUS.lg)
                .backgroundColor(this.theme().surface2);
            } else {
              Row()
                .width(214)
                .height(162)
                .borderRadius(RADIUS.lg)
                .backgroundColor(this.theme().surface2);
            }

            Column()
              .width(214)
              .height(162)
              .borderRadius(RADIUS.lg)
              .linearGradient({
                direction: GradientDirection.Bottom,
                colors: [['#14000000', 0.0], ['#73000000', 1.0]]
              });

            Text('精选')
              .fontSize(10)
              .fontWeight(FontWeight.Bold)
              .fontColor('#FFFFFF')
              .padding({ left: 8, right: 8, top: 3, bottom: 3 })
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.theme().accent)
              .position({ x: 10, y: 10 });

            Text('▶')
              .fontSize(12)
              .fontColor('#FFFFFF')
              .width(32)
              .height(32)
              .textAlign(TextAlign.Center)
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.theme().accent)
              .margin({ right: 10, bottom: 10 });
          }
          .width(214)
          .height(162)
          .borderRadius(RADIUS.lg)
          .clip(true)
          .shadow({ radius: 24, color: '#55000000', offsetX: 0, offsetY: 10 })
          .animation({ duration: 420, curve: Curve.EaseOut })
          .onClick(() => {
            const current = this.currentVideo();
            if (current) {
              this.onSelect(current.mediaKey);
            }
          });
        }
        .width('100%')
        .height(174)
        .clip(false);

        Column({ space: 3 }) {
          Text(this.currentVideo()?.title || '精选推荐')
            .fontSize(16)
            .fontWeight(FontWeight.Bold)
            .fontColor(this.theme().textPrimary)
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis });

          if (this.currentVideo()?.updateStatus) {
            Text(this.currentVideo()!.updateStatus)
              .fontSize(12)
              .fontColor(this.theme().textSecondary)
              .maxLines(1);
          }
        }
        .width('100%')
        .alignItems(HorizontalAlign.Center)
        .animation({ duration: 240, curve: Curve.EaseOut });

        Row({ space: 6 }) {
          ForEach(this.items.slice(0, 5), (item: HomeVideo, index: number) => {
            Row()
              .width(this.activeIndex === index ? 18 : 6)
              .height(6)
              .borderRadius(RADIUS.pill)
              .backgroundColor(this.activeIndex === index ? this.theme().accent : this.theme().surface2)
              .animation({ duration: 240, curve: Curve.EaseOut })
              .onClick(() => {
                this.activeIndex = index;
              });
          }, (item: HomeVideo) => item.mediaKey);
        }
        .width('100%')
        .justifyContent(FlexAlign.Center)
        .margin({ top: 4 });
      }
      .width('100%')
      .padding({ top: 14, bottom: 12, left: 12, right: 12 })
      .borderRadius(RADIUS.xl)
      .radialGradient({
        center: ['50%', '24%'],
        radius: '76%',
        colors: [[this.auraColor(), 0.0], ['#00000000', 1.0]]
      })
      .animation({ duration: 450, curve: Curve.EaseOut });
    }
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

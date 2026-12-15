import { RelatedVideoItem } from '../common/network/AnimeRelatedCatalog';
import { paletteFor, RADIUS, SPACE, ThemePalette } from '../common/theme/CapsuleTheme';
import { PosterVideoCard } from './VideoCards';

@Component
export struct RelatedVideoSections {
  @Prop darkMode: boolean = true;
  @Prop seriesItems: RelatedVideoItem[] = [];
  @Prop recommendations: RelatedVideoItem[] = [];
  private seriesScroller: Scroller = new Scroller();
  onSelectVideo: (mediaKey: string) => void = () => {};

  private theme(): ThemePalette {
    return paletteFor(this.darkMode);
  }

  private scoreBadge(score: string | undefined): string {
    if (!score) {
      return '';
    }
    const val = Number(score);
    return Number.isFinite(val) && val > 0 && val <= 10 ? '★ ' + score : '';
  }

  private seriesCaption(item: RelatedVideoItem): string {
    const parts: string[] = [];
    if (item.year) {
      parts.push(item.year);
    }
    const kind = item.contentType ? item.contentType.split('·')[0].trim() : (item.mediaType || '');
    if (kind) {
      parts.push(kind);
    }
    return parts.join(' · ');
  }

  private recommendationRows(): RelatedVideoItem[][] {
    const rows: RelatedVideoItem[][] = [];
    for (let i = 0; i < this.recommendations.length; i += 3) {
      rows.push(this.recommendations.slice(i, i + 3));
    }
    return rows;
  }

  build() {
    Column({ space: SPACE.section }) {
      if (this.seriesItems.length > 0) {
        Column({ space: SPACE.md }) {
          Row() {
            Text('系列作品')
              .fontSize(16)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.theme().textPrimary);
            Blank();
            Text('共 ' + String(this.seriesItems.length) + ' 部')
              .fontSize(12)
              .fontColor(this.theme().textSecondary);
          }
          .width('100%');

          Stack({ alignContent: Alignment.End }) {
            Scroll(this.seriesScroller) {
              Row({ space: SPACE.md }) {
                ForEach(this.seriesItems, (item: RelatedVideoItem) => {
                  Column({ space: SPACE.xs }) {
                    Stack({ alignContent: Alignment.BottomStart }) {
                      if (item.coverUrl) {
                        Image(item.coverUrl)
                          .width('100%')
                          .aspectRatio(2 / 3)
                          .objectFit(ImageFit.Cover)
                          .borderRadius(RADIUS.md)
                          .backgroundColor(this.theme().surface2);
                      } else {
                        Column() {
                          Text(item.title.slice(0, 1) || '影')
                            .fontSize(22)
                            .fontWeight(FontWeight.Bold)
                            .fontColor(this.theme().textSecondary);
                        }
                        .width('100%')
                        .aspectRatio(2 / 3)
                        .justifyContent(FlexAlign.Center)
                        .alignItems(HorizontalAlign.Center)
                        .borderRadius(RADIUS.md)
                        .backgroundColor(this.theme().surface2);
                      }

                      if (this.scoreBadge(item.score)) {
                        Row() {
                          Blank();
                          Text(this.scoreBadge(item.score))
                            .fontSize(10)
                            .fontWeight(FontWeight.Bold)
                            .fontColor('#FFB86C')
                            .padding({ left: 6, right: 6, top: 3, bottom: 3 })
                            .borderRadius(RADIUS.pill)
                            .backgroundColor(this.theme().badgeBg);
                        }
                        .width('100%')
                        .padding(6)
                        .position({ x: 0, y: 0 });
                      }

                      if (item.updateStatus) {
                        Text(item.updateStatus)
                          .fontSize(10)
                          .fontWeight(FontWeight.Bold)
                          .fontColor('#FFFFFF')
                          .maxLines(1)
                          .textOverflow({ overflow: TextOverflow.Ellipsis })
                          .padding({ left: 7, right: 7, top: 3, bottom: 3 })
                          .borderRadius(RADIUS.pill)
                          .backgroundColor(this.theme().accent)
                          .margin(6);
                      }
                    }
                    .width('100%')
                    .borderRadius(RADIUS.md)
                    .clip(true)
                    .border({ width: 1, color: this.theme().outline });

                    Text(item.title || '未命名视频')
                      .fontSize(13)
                      .fontWeight(FontWeight.Bold)
                      .fontColor(this.theme().textPrimary)
                      .maxLines(2)
                      .lineHeight(18)
                      .textOverflow({ overflow: TextOverflow.Ellipsis })
                      .width('100%');

                    if (this.seriesCaption(item)) {
                      Text(this.seriesCaption(item))
                        .fontSize(11)
                        .fontColor(this.theme().textSecondary)
                        .maxLines(1)
                        .textOverflow({ overflow: TextOverflow.Ellipsis })
                        .width('100%');
                    }
                  }
                  .width(108)
                  .alignItems(HorizontalAlign.Start)
                  .onClick(() => this.onSelectVideo(item.mediaKey));
                }, (item: RelatedVideoItem) => item.mediaKey);
              }
              .padding({ right: 22 });
            }
            .scrollable(ScrollDirection.Horizontal)
            .scrollBar(BarState.Off)
            .width('100%');

            Row()
              .width(22)
              .height(162)
              .linearGradient({
                direction: GradientDirection.Left,
                colors: [[this.theme().pageBg, 0.0], [this.theme().pageBgTransparent, 1.0]]
              })
              .hitTestBehavior(HitTestMode.None);
          }
          .width('100%');
        }
        .width('100%');
      }

      if (this.recommendations.length > 0) {
        Column({ space: SPACE.md }) {
          Row() {
            Text('相关推荐')
              .fontSize(16)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.theme().textPrimary);
            Blank();
          }
          .width('100%');

          Column({ space: SPACE.lg }) {
            ForEach(this.recommendationRows(), (row: RelatedVideoItem[], rowIdx: number) => {
              Row({ space: SPACE.md }) {
                ForEach(row, (video: RelatedVideoItem) => {
                  Column() {
                    PosterVideoCard({
                      darkMode: this.darkMode,
                      video: video,
                      badgeText: this.scoreBadge(video.score),
                      onSelect: (key: string) => this.onSelectVideo(key)
                    });
                  }
                  .layoutWeight(1);
                }, (video: RelatedVideoItem) => video.mediaKey);

                if (row.length === 1) {
                  Blank().layoutWeight(1);
                  Blank().layoutWeight(1);
                } else if (row.length === 2) {
                  Blank().layoutWeight(1);
                }
              }
              .width('100%')
              .alignItems(VerticalAlign.Top);
            }, (_row: RelatedVideoItem[], rowIdx: number) => 'rec_row_' + String(rowIdx));
          }
          .width('100%');
        }
        .width('100%');
      }
    }
    .width('100%');
  }
}

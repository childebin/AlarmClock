@Entry
@Component
struct Index {
  build() {
    Column({ space: 12 }) {
      Text('闹钟')
        .fontSize(28)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FFFFFF')
      Text('鸿蒙版工程骨架已就绪')
        .fontSize(15)
        .fontColor('#E94560')
      Text('业务代码待实现，详见 HarmonyOS/README.md')
        .fontSize(13)
        .fontColor('#888888')
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .backgroundColor('#1A1A2E')
  }
}

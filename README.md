# SaveGram

App tải video, ảnh, story từ TikTok, Instagram và Facebook, không cần server riêng. Bản Android viết bằng Kotlin và Jetpack Compose, bản iPhone viết bằng Swift và SwiftUI.

> Chỉ dùng cho mục đích cá nhân. Tôn trọng bản quyền của chủ nội dung. App không vượt qua tài khoản riêng tư và không tự giải CAPTCHA.

## Tải app

### [⬇ Tải SaveGram.apk](https://github.com/sontungododod123/SaveGram/releases/latest/download/SaveGram.apk)

Link này luôn trỏ tới bản mới nhất, không cần đăng nhập GitHub. Mở bằng điện thoại Android 8.0 trở lên, tải về rồi bấm vào file để cài. Nếu được hỏi, cho phép trình duyệt cài ứng dụng.

Khi có bản mới, app tự báo và tải. Muốn kiểm tra ngay thì vào **Cài đặt → Kiểm tra bản cập nhật**.

### [⬇ Tải SaveGram.ipa cho iPhone](https://github.com/sontungododod123/SaveGram/releases/download/ios/SaveGram.ipa)

Cần iOS 17 trở lên và một máy tính. Apple không cho cài thẳng file IPA từ trình duyệt, nên phải ký bằng Apple ID của bạn:

1. Cài [Sideloadly](https://sideloadly.io) trên máy tính, rồi cắm iPhone bằng cáp và bấm **Tin cậy** trên iPhone.
2. Kéo `SaveGram.ipa` vào Sideloadly, nhập Apple ID, bấm **Start**. Để nguyên phần tiện ích mở rộng (đừng bật *Remove app extensions*), nếu không sẽ mất nút Chia sẻ và Dynamic Island.
3. Trên iPhone: **Cài đặt → Cài đặt chung → VPN & Quản lý thiết bị**, bấm vào Apple ID của bạn rồi **Tin cậy**. Bật **Cài đặt → Quyền riêng tư & Bảo mật → Chế độ nhà phát triển** nếu iPhone yêu cầu.

Apple ID miễn phí chỉ ký được 7 ngày. Hết hạn thì cài đè lại bằng Sideloadly, dữ liệu trong app vẫn còn. Khi có bản mới, app báo ở màn hình chính, nhưng iPhone không cho app tự cài.

## App làm được gì

- **Tải:** dán link, chia sẻ từ app khác, hoặc bấm nút trong Cài đặt nhanh. Bài lẻ, story, highlight, ảnh đại diện, cả trang hay chỉ 30 bài mới nhất. File chọn riêng được tải trước cả trang đang chờ. Chia sẻ từ app khác thì thẻ tải hiện ngay trên app đó, không phải chuyển sang SaveGram.
- **Trang đã ghim:** tối đa 20 trang, app tự kiểm tra khi mở và mỗi 3 giờ trong nền (đổi hoặc tắt trong Cài đặt). Avatar có dấu +N khi có bài, story hay thay đổi mới, và tải hết được trong một lần bấm.
- **Thông báo:** trang ghim có bài, story, highlight mới, hoặc đổi tên, tiểu sử, ảnh đại diện, caption, tên highlight. Chữ bị đổi được tô màu. Khi bật khoá ứng dụng, thông báo của hệ thống không nêu tên trang.
- **Lướt Instagram:** story và bài viết của những người bạn theo dõi, tải ngay tại chỗ; danh sách đang theo dõi và người theo dõi, ghim được từng người. Cần đăng nhập.
- **Thư viện:** mỗi trang một album, lướt xem toàn màn hình, yêu thích, tìm theo tên, caption và hashtag, kéo tay để chọn nhiều file. Xoá nhầm thì hoàn tác hoặc lấy lại trong Đã xoá gần đây (Android 11 trở lên).
- **Dọn nhanh:** vuốt thẻ để giữ hoặc xoá, theo file nặng nhất, file trùng nhau hoặc file cũ nhất.
- **Nhìn lại:** tổng kết tháng trước, và cả năm vào dịp cuối năm. Số liệu lấy từ danh sách tải trên máy, không gửi đi đâu.
- **Công cụ:** cắt video và tách âm thanh không nén lại, bỏ tiếng, lưu một khung hình thành ảnh, đặt hình nền, đăng lại kèm caption.
- **Giao diện:** sáng, tối, bảy màu để chọn, đoạn mở và tắt app có thể bỏ trong Cài đặt.
- **Khoá ứng dụng:** mở bằng vân tay, khuôn mặt hoặc khoá màn hình của máy (Cài đặt → Bảo mật). Khoá lại sau 1 phút rời app. Thẻ tải khi chia sẻ không bị khoá, và file đã tải vẫn nằm trong ứng dụng ảnh.
- **Sao lưu:** cài đặt, trang ghim, thông báo, lịch sử tải và yêu thích vào một file JSON. Phiên đăng nhập chỉ đi kèm khi bạn đặt mật khẩu, và được mã hoá bằng mật khẩu đó (PBKDF2, AES-256-GCM). Không có ảnh và video trong file.

## Yêu cầu

| Thứ cần có | Phiên bản |
|---|---|
| JDK | 17 trở lên (đã build bằng JDK 21) |
| Android SDK | Platform 37.1, Build-Tools 36.0.0. Gradle tự tải phần thiếu nếu bạn đã chấp nhận license |
| Thiết bị | Android 8.0 (API 26) trở lên |

Không cần cài Gradle, `gradlew` sẽ tự tải. Cần cho Gradle biết vị trí SDK bằng **một** trong hai cách:

- tạo file `local.properties` với dòng `sdk.dir=C\:\\Users\\<tên>\\Android\\Sdk`
- hoặc đặt biến môi trường `ANDROID_HOME`

## Build bản debug

```powershell
.\gradlew.bat assembleDebug
```

APK nằm ở `app/build/outputs/apk/debug/app-debug.apk`. Cài vào máy đang bật Gỡ lỗi USB:

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Chạy test:

```powershell
.\gradlew.bat testDebugUnitTest
```

## Ký và build bản release

1. Tạo keystore, chỉ làm một lần. Giữ file này cẩn thận: mất nó thì không cập nhật được app đã cài.

   ```powershell
   keytool -genkeypair -v -keystore savegram.jks -alias savegram -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Tạo file `keystore.properties` ở thư mục gốc. File này và `*.jks` đã nằm trong `.gitignore`.

   ```properties
   storeFile=savegram.jks
   storePassword=mật_khẩu_của_bạn
   keyAlias=savegram
   keyPassword=mật_khẩu_của_bạn
   ```

3. Build:

   ```powershell
   .\gradlew.bat assembleRelease
   ```

   APK nằm ở `app/build/outputs/apk/release/app-release.apk`. Nếu thiếu `keystore.properties`, Gradle tạo `app-release-unsigned.apk`, bản này **không cài được**.

   Bản build tay như trên **không tự cập nhật** vì chưa có địa chỉ cập nhật. Để phát cho người dùng, hãy làm theo mục dưới.

## Phát hành và ép cập nhật

Mỗi khi app được mở hoặc quay lại màn hình, nó hỏi máy chủ xem có bản mới không (tối đa một lần mỗi giờ). Có bản mới thì màn hình cập nhật che toàn bộ app: tự tải khi có Wi-Fi, hỏi trước khi dùng mạng có tính dung lượng, rồi mở trình cài đặt. Android luôn bắt người dùng bấm **Cập nhật**, app thường không thể cài im lặng.

App vẫn mở bình thường khi không hỏi được máy chủ, và cho bấm **Để sau** khi file phát hành bị lỗi (sai checksum, sai khoá ký, sai phiên bản, không tải được).

### Cách 1: phát hành từ máy này

Cần có `savegram.jks` và `keystore.properties` ở thư mục gốc. Mỗi lần sửa, tăng `appVersion` trong `gradle.properties` rồi commit và đẩy `main`. Sau đó chạy một lệnh:

```powershell
node tools/release.mjs "Ghi chú cập nhật"
```

Lệnh này chạy test, build, ký rồi gửi APK lên một nhánh tạm. `.github/workflows/publish.yml` đăng nó lên **Releases** và xoá nhánh đó. Khoá ký không rời khỏi máy. Mọi máy đang dùng bản cũ sẽ bị yêu cầu cập nhật.

### Cách 2: để GitHub tự phát hành

Chuẩn bị, chỉ làm một lần:

1. Đưa mã nguồn lên một repo GitHub **công khai**. Repo riêng tư thì app không tải được bản mới.
2. Tạo `savegram.jks` như bước 1 ở mục trên, alias phải là `savegram`, hai mật khẩu giống nhau.
3. Vào **Settings → Secrets and variables → Actions** của repo, thêm hai secret:
   - `KEYSTORE_PASSWORD`: mật khẩu keystore
   - `KEYSTORE_BASE64`: nội dung keystore. Lệnh sau chép nó vào clipboard:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\savegram.jks")) | Set-Clipboard
   ```

Mỗi lần ra bản mới: commit thay đổi, rồi đẩy một tag có số lớn hơn bản trước. Dòng đầu của commit sẽ hiện trong app làm ghi chú cập nhật.

```powershell
git tag v1.1.0
```

```powershell
git push origin v1.1.0
```

`.github/workflows/release.yml` chạy test, build, ký rồi đăng APK kèm `update.json` lên trang **Releases**. Mọi máy đang dùng bản cũ sẽ bị yêu cầu cập nhật, nên hãy thử bản đó trước khi đẩy tag.

### Cần nhớ

- **Bản đầu tiên cũng phải lấy từ trang Releases.** Bản debug ký bằng khoá khác và không tự cập nhật, phải gỡ ra trước khi cài bản release. Gỡ app sẽ mất lịch sử và đăng nhập, nên hãy **Sao lưu** trong Cài đặt trước. File đã tải vẫn còn trong ứng dụng ảnh, nhưng Android không cho bản cài lại thấy chúng nữa, nên Thư viện trong app sẽ trống.
- **Mất keystore là mất đường cập nhật.** Người dùng sẽ phải gỡ app rồi cài lại.
- Muốn rút một bản lỗi: xoá release đó trên GitHub. Ai chưa cài sẽ không bị ép nữa. Ai đã cài thì cần một bản có số lớn hơn, Android không cho hạ phiên bản.

### Dùng máy chủ khác thay cho GitHub

Chỗ nào phục vụ được file tĩnh qua `https` đều dùng được. Có `keystore.properties` rồi thì chạy hai lệnh sau và tải mọi file trong `dist/` lên thư mục đó:

```powershell
.\gradlew.bat assembleRelease "-PappVersion=1.1.0" "-PupdateUrl=https://vidu.com/savegram/update.json"
```

```powershell
node tools/update-manifest.mjs https://vidu.com/savegram "Ghi chú cập nhật"
```

## Cấu trúc

```
app/src/main/java/com/savegram/app/
├── domain/            Không phụ thuộc mạng hay giao diện
│   ├── link/          LinkParser: nhận diện mọi dạng link
│   ├── model/         Media, Profile, DownloadTask, ErrorKind, AppSettings
│   ├── repository/    Interface mà UI sử dụng
│   ├── Recap.kt       Tổng kết một tháng hoặc một năm từ danh sách tải
│   ├── Plan.kt        Từ một danh sách bài ra những file cần tải, kể cả file đã xoá khỏi máy
│   └── FileNamer.kt   Đặt tên file theo mẫu
├── data/
│   ├── extractor/     TikTok, Instagram, Facebook, yt-dlp. Nền tảng đổi API thì sửa ở đây
│   ├── net/           OkHttp, cookie, giãn cách request, WebView chạy trang của nền tảng
│   ├── account/       Phiên đăng nhập, mã hoá bằng Android Keystore
│   ├── download/      Hàng đợi, tải tiếp bằng HTTP Range, lưu MediaStore. Remuxer.kt ghép, cắt và tách tiếng
│   ├── update/        Tìm, tải và xác minh bản mới của app
│   ├── db/ settings/ log/
│   ├── Backup.kt                Ghi và đọc bản sao lưu
│   ├── PageRepositoryImpl.kt    Trang đã ghim, nhận ra bài và story mới từ lần xem trước
│   └── MediaRepositoryImpl.kt   Chọn extractor, tự chuyển sang yt-dlp khi lỗi
├── ui/                Mỗi màn hình một package, ViewModel nằm cùng chỗ. Màu, cỡ chữ ở theme/, chuyển động ở common/Motion.kt, đoạn mở và tắt app ở common/Curtain.kt
└── di/                Hilt
```

Ảnh và video của mọi người đều được lưu vào `DCIM/SaveGram/`, âm thanh vào `Music/SaveGram/`. Một thư mục nên chỉ cần bật sao lưu một lần trong Google Photos. Album theo người trong Thư viện lấy từ lịch sử tải và tên file.

## Khi TikTok, Instagram hoặc Facebook thay đổi

Trước tiên vào **Cài đặt → Cập nhật yt-dlp**. Việc này thường đủ để tải lại được bài đơn mà không cần build lại app.

Nếu vẫn lỗi: bật **Cài đặt → Ghi log gỡ lỗi**, thử lại thao tác bị lỗi, rồi **Gửi file log**. Log ghi lại request nào trả về mã gì, không chứa cookie.

| Triệu chứng | Nơi cần sửa |
|---|---|
| Thiếu ảnh/video, sai caption, lỗi "không đọc được dữ liệu" | `InstagramParser.kt`, `TikTokParser.kt` hoặc `FacebookParser.kt` |
| Instagram báo lỗi khi gọi một chức năng | `InstagramApi` và hàm `problem()` trong `InstagramExtractor.kt` |
| Không mở được bài Instagram nào | `embeddedPost()` trong `InstagramParser.kt` và `PAGE_HEADERS` trong `InstagramExtractor.kt`: app đọc dữ liệu nhúng trong trang bài viết |
| Quét profile TikTok không ra video | `WATCH_LISTS` và `SCROLL` trong `WebHost.kt` |
| Story TikTok không ra | `OPEN_STORY` trong `WebHost.kt` |
| Story Facebook không mở được | `stories()` trong `FacebookParser.kt`; log có dòng `wanted=…` mô tả dữ liệu nhận được |
| Highlight Facebook không hiện | `HIGHLIGHTS` trong `WebHost.kt` |
| Dạng link mới | `LinkParser.kt` |

Cách làm: lưu JSON mới vào `app/src/test/resources/` (nhớ xoá thông tin cá nhân), thêm trường hợp vào `ParserTest.kt`, sửa parser cho tới khi test đạt. Muốn thêm nền tảng khác thì cài đặt interface `MediaExtractor` hoặc `ProfileExtractor` rồi thêm vào danh sách trong `MediaRepositoryImpl.kt`.

## Giới hạn đã biết

- **Instagram:** khách xem được 12 bài mới nhất, các Reels đầu tiên và bài lẻ. Cần đăng nhập để xem bài cũ hơn, story và highlight.
- **Facebook:** khách xem được bài lẻ, video, Reels, 8 ảnh và 9 video mới nhất của một trang công khai. Cần đăng nhập để xem thêm, xem story và highlight. Video trên 720p có hình và tiếng tách riêng: app tải cả hai rồi ghép lại, không nén lại. Các bản này dùng AV1 hoặc VP9, nên app chỉ chọn khi điện thoại giải mã được.
- **TikTok:** trang được mở trong WebView thật. Nếu TikTok hiện CAPTCHA, app đưa trang lên để bạn tự giải.
- **Tự kiểm tra trang ghim** dùng khách trước, tài khoản sau. Story của người bạn theo dõi được dò bằng một request chung; trang bạn không theo dõi chỉ có story khi bật "Tìm cả story", mỗi trang tốn thêm một request bằng tài khoản. Android có thể hoãn lượt chạy nền khi máy yếu pin hoặc hãng máy chặn chạy nền.
- App không báo "bài đã bị xoá" hay "highlight đã bị xoá", vì một câu trả lời thiếu của nền tảng trông giống hệt như vậy.
- App giãn cách request và dừng 10 phút khi gặp lỗi 429 hoặc checkpoint, kể cả khi app bị tắt rồi mở lại. Quét profile rất lớn vẫn có rủi ro cho tài khoản, nên cân nhắc dùng tài khoản phụ.
- Đoạn tắt app chỉ chạy khi bấm hoặc vuốt quay lại ở Trang chủ. Vuốt về màn hình chính thì Android tự vẽ, app không xen vào được.
- "File trùng nhau" so dung lượng, đoạn đầu và đoạn cuối của file, không đọc cả file.
- Cắt video không nén lại, nên điểm đầu chỉ dừng được ở khung hình gốc (keyframe), thường cách nhau vài giây.
- Âm thanh tách từ video là M4A, không phải MP3: app chép nguyên luồng AAC gốc, không nén lại. Nhạc của bài ảnh TikTok giữ đúng định dạng gốc, thường là MP3.
- Nội dung riêng tư chỉ mở được khi tài khoản đang đăng nhập vốn được phép xem, ví dụ bạn đang theo dõi tài khoản đó. App không vượt qua giới hạn này.

## Bản iPhone

Mã nằm trong `ios/`, có số phiên bản riêng (`MARKETING_VERSION` trong `ios/project.yml`). Windows không build được, nên `.github/workflows/ios.yml` làm trên máy Mac của GitHub: chạy test, mở từng màn hình trên iPhone mô phỏng và chụp lại, rồi đóng `SaveGram.ipa`.

- Đẩy lên `main` thì IPA thay file cũ trong bản phát hành `ios`. Bản này không bao giờ được đánh dấu *latest*, vì app Android tìm bản cập nhật ở đó.
- Trước khi phát hành: tăng `MARKETING_VERSION` và sửa `ios/NOTES.md`, app hiện nội dung này khi báo bản mới.
- Phần đọc trang ở `ios/App/Core/*Parser.swift` giống các parser Kotlin. Nền tảng đổi trang thì phải sửa cả hai bên; hai bộ test dùng chung dữ liệu mẫu trong `app/src/test/resources`.

Các tính năng giống bản Android. Riêng iPhone có thêm: video chạy tiếp trong cửa sổ nhỏ (PiP), AirPlay, tiến độ tải trên Dynamic Island, nút **Tải link đã chép** trong Trung tâm điều khiển (iOS 18), Phím tắt và khi giữ biểu tượng app.

Những chỗ iOS không cho làm như Android:

- App không xem được mục Đã xoá gần đây. File xoá nhầm lấy lại trong app Ảnh, giữ 30 ngày.
- Không đặt được hình nền, không lấy được màu theo hình nền, không có đoạn hoạt hình khi tắt app.
- App không tự cập nhật được, chỉ báo khi có bản mới.
- Không có yt-dlp dự phòng, và không có video VP9 của Facebook vì iPhone không phát được.
- Lúc nào kiểm tra trang ghim trong nền là do iOS quyết định.

Giao diện iPhone chỉ có tiếng Việt.

## GitHub Actions

`.github/workflows/build.yml` chạy test và build APK debug mỗi lần push. Tải APK ở tab **Actions → lần chạy → Artifacts**. `.github/workflows/release.yml` phát hành bản mới khi có tag, xem [Phát hành và ép cập nhật](#phát-hành-và-ép-cập-nhật).

import SwiftUI
import UniformTypeIdentifiers
import UserNotifications

struct SettingsView: View {
    @Environment(Settings.self) private var settings
    @Environment(Accounts.self) private var accounts
    @Environment(Updates.self) private var updates
    @Environment(Downloads.self) private var downloads
    @Environment(Router.self) private var router
    @State private var leaving: Account?
    @State private var looking = false
    @State private var sharing: Shared?
    @State private var clearing = false

    var body: some View {
        Form {
            if let newer = updates.newer { NewVersion(release: newer).listRowInsets(.init()).listRowBackground(Color.clear).padding(.horizontal, -16) }
            accountSection
            fetching
            watching
            safety
            privacy
            looks
            about
        }
        .readable().navigationTitle("Cài đặt")
        .confirmationDialog("Đăng xuất \(leaving?.username ?? "")?", isPresented: Binding { leaving != nil } set: { if !$0 { leaving = nil } }, titleVisibility: .visible, presenting: leaving) { account in
            Button("Đăng xuất", role: .destructive) { do { try Hub.shared.media.logout(account); router.logins += 1 } catch { router.say("Không xoá được phiên khỏi Keychain", "exclamationmark.triangle.fill", bad: true) } }
        } message: { _ in Text("Phiên đăng nhập bị xoá khỏi iPhone này. File đã tải vẫn còn.") }
        .confirmationDialog("Xoá lịch sử tải?", isPresented: $clearing, titleVisibility: .visible) { Button("Xoá lịch sử", role: .destructive) { downloads.clearHistory() } } message: { Text("Thư viện trong app sẽ trống. File trong app Ảnh không bị xoá.") }
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
        .onChange(of: settings.now.watchHours) { _, hours in if hours > 0 { Task { _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) } } }
    }

    @ViewBuilder private var fetching: some View {
        @Bindable var settings = settings
        Section {
            LabeledContent { TextField("SaveGram", text: $settings.now.folder).multilineTextAlignment(.trailing).submitLabel(.done) } label: { Tile("Album Ảnh", "photo.on.rectangle", .pink) }
            Picker(selection: $settings.now.quality) { Text("Cao nhất").tag(Quality.BEST); Text("720p").tag(Quality.HD720); Text("Nhẹ nhất").tag(Quality.SMALLEST) } label: { Tile("Chất lượng", "sparkles.tv.fill", .indigo) }
            Stepper(value: $settings.now.parallel, in: 1...6) { Tile("Tải cùng lúc: \(settings.now.parallel)", "square.stack.3d.down.right.fill", .teal) }
            Toggle(isOn: $settings.now.wifiOnly) { Tile("Chỉ tải bằng Wi-Fi", "wifi", .blue) }.onChange(of: settings.now.wifiOnly) { downloads.pump() }
            Toggle(isOn: $settings.now.autoDownloadOnShare) { Tile("Tải ngay khi mở link", "bolt.fill", .orange) }
            Toggle(isOn: $settings.now.watermark) { Tile("Giữ logo TikTok", "music.note", Color(uiColor: .darkGray)) }
            NavigationLink { NameView() } label: { Tile("Tên file", "character.cursor.ibeam", .brown) }
            NavigationLink(value: Route.history) { Tile("Lịch sử tải", "clock.arrow.circlepath", .indigo) }
        } header: { Text("Tải xuống") } footer: { Text("Đổi tên album chỉ áp dụng cho file tải từ lúc này. Album cũ vẫn còn.") }
    }

    @ViewBuilder private var watching: some View {
        @Bindable var settings = settings
        Section {
            Picker(selection: $settings.now.watchHours) { Text("Tắt").tag(0); ForEach([1, 3, 6, 12, 24], id: \.self) { Text("Mỗi \($0) giờ").tag($0) } } label: { Tile("Tự xem trang", "pin.fill", .orange) }
            Toggle(isOn: $settings.now.checkStories) { Tile("Xem cả story", "circle.dashed", .pink) }
        } header: { Text("Trang đã ghim") } footer: { Text("iPhone tự quyết định lúc nào cho app chạy nền, nên giờ chỉ là tương đối. App luôn xem lại khi bạn mở nó.") }
    }

    @ViewBuilder private var safety: some View {
        @Bindable var settings = settings
        Section {
            Toggle(isOn: $settings.now.guestOnly) { Tile("Không dùng tài khoản cho nội dung công khai", "person.fill.xmark", .gray) }
            Stepper(value: $settings.now.coolDownMinutes, in: 5...120, step: 5) { Tile("Nghỉ \(settings.now.coolDownMinutes) phút khi bị giới hạn", "hourglass", .red) }
        } header: { Text("Giữ an toàn tài khoản") } footer: { Text("Khi nền tảng báo quá nhiều yêu cầu, app ngừng dùng tài khoản trong khoảng này. Đặt ngắn hơn thì dễ bị giới hạn lại.") }
    }

    @ViewBuilder private var privacy: some View {
        @Bindable var settings = settings
        Section("Riêng tư") {
            Toggle(isOn: Binding { settings.now.locked } set: { on in
                if !on { settings.now.locked = false } else { Task { if await Door.proves() { settings.now.locked = true } else { router.say("iPhone chưa có mật mã, hoặc bạn đã huỷ", "lock.open.fill", bad: true) } } }
            }) { Tile("Khoá bằng Face ID hoặc mật mã", "faceid", .green) }
            NavigationLink { BackupView() } label: { Tile("Sao lưu và khôi phục", "externaldrive.fill", .teal) }
            Button("Xoá lịch sử tải", role: .destructive) { clearing = true }
        }
    }

    @ViewBuilder private var looks: some View {
        @Bindable var settings = settings
        Section("Giao diện") {
            Picker(selection: $settings.now.theme) { Text("Theo iPhone").tag(ThemeMode.SYSTEM); Text("Sáng").tag(ThemeMode.LIGHT); Text("Tối").tag(ThemeMode.DARK) } label: { Tile("Nền", "circle.lefthalf.filled", Color(uiColor: .darkGray)) }
            Toggle(isOn: $settings.now.curtain) { Tile("Hiệu ứng khi mở app", "wand.and.stars", .purple) }
            NavigationLink { GestureHelp() } label: { Tile("Thao tác vuốt và chạm", "hand.draw.fill", .orange) }
            VStack(alignment: .leading, spacing: 12) {
                Tile("Màu", "paintpalette.fill", .pink)
                HStack(spacing: 0) {
                    ForEach(Accent.allCases, id: \.self) { accent in
                        Button { withAnimation { settings.now.accent = accent } } label: {
                            Circle().fill(LinearGradient(colors: [accent.field.base, accent.field.two], startPoint: .center, endPoint: .bottomTrailing)).frame(width: 34, height: 34)
                                .overlay { if settings.now.accent == accent { Image(systemName: "checkmark").font(.footnote.weight(.black)).foregroundStyle(.white) } }.frame(maxWidth: .infinity, minHeight: 44).contentShape(.rect)
                        }
                        .buttonStyle(.plain).accessibilityLabel(accent.label).accessibilityAddTraits(settings.now.accent == accent ? .isSelected : [])
                    }
                }
            }
        }
    }

    @ViewBuilder private var about: some View {
        @Bindable var settings = settings
        Section {
            LabeledContent { Text(Updates.version) } label: { Tile("Phiên bản", "info", .blue) }
            Button { Task { looking = true; let ok = await updates.look(asked: true); looking = false; router.say(ok ? updates.newer == nil ? "Bạn đang dùng bản mới nhất" : "Có bản mới" : "Không kiểm tra được, hãy thử lại", ok ? "checkmark.circle.fill" : "wifi.slash", bad: !ok) } } label: {
                HStack { Text("Kiểm tra bản mới"); Spacer(); if looking { ProgressView() } }
            }
            Button("Xoá bộ nhớ đệm ảnh") { Pictures.shared.clear(); router.say("Đã xoá") }
            Toggle(isOn: $settings.now.debugLog) { Tile("Ghi nhật ký lỗi", "ladybug.fill", .gray) }
            if settings.now.debugLog { Button("Gửi nhật ký") { if FileManager.default.fileExists(atPath: AppLog.file.path(percentEncoded: false)) { sharing = .init(urls: [AppLog.file]) } else { router.say("Nhật ký còn trống", "doc", bad: true) } } }
        } header: { Text("Ứng dụng") } footer: { Text("SaveGram chỉ dành cho mục đích cá nhân. Hãy tôn trọng bản quyền của chủ nội dung: chỉ tải nội dung của bạn hoặc khi được cho phép, và không đăng lại nếu chưa được đồng ý. Ứng dụng không liên kết với TikTok, Instagram hay Facebook.").padding(.top, 12) }
    }

    private var accountSection: some View {
        Section {
            ForEach(accounts.all) { account in
                HStack(spacing: 14) {
                    Image(systemName: account.platform.symbol).font(.footnote.weight(.bold)).foregroundStyle(.white).frame(width: 36, height: 36).background(account.platform.field.base, in: .circle)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(account.username).font(.headline)
                        Text(account.expired ? "Phiên đã hết hạn, hãy đăng nhập lại" : !account.active ? "Bấm để dùng" : Hub.shared.gate.resting(account.platform).map { "Đang nghỉ, dùng lại được lúc \(Say.clock($0))" } ?? "Đang dùng").font(.footnote).foregroundStyle(account.expired ? .red : .secondary)
                    }
                    Spacer()
                    if account.active { Image(systemName: account.expired ? "exclamationmark.circle.fill" : "checkmark.circle.fill").foregroundStyle(account.expired ? .red : Paint.good) }
                }
                .contentShape(.rect)
                .onTapGesture { if account.expired { router.login = account.platform } else if !account.active { try? Hub.shared.media.activate(account); router.logins += 1 } }
                .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton)
                .swipeActions { Button("Đăng xuất", role: .destructive) { leaving = account } }
                .contextMenu { Button("Đăng xuất", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) { leaving = account } }
            }
            Menu { ForEach(Platform.allCases) { one in Button(one.label, systemImage: one.symbol) { router.login = one } } } label: { Label("Thêm tài khoản", systemImage: "plus.circle.fill").frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect) }
        } header: { Text("Tài khoản") } footer: { Text("Vuốt sang trái để đăng xuất. Phiên đăng nhập được mã hoá trong Keychain của iPhone này.") }
    }
}

/// A row of the settings with its symbol on a small coloured square.
private struct Tile: View {
    let title: String, symbol: String, color: Color
    init(_ title: String, _ symbol: String, _ color: Color) { (self.title, self.symbol, self.color) = (title, symbol, color) }
    var body: some View {
        Label { Text(title) } icon: { Image(systemName: symbol).font(.system(size: 14, weight: .semibold)).foregroundStyle(.white).frame(width: 29, height: 29).background(color.gradient, in: .rect(cornerRadius: 7, style: .continuous)) }
    }
}

/// What the fingers can do. None of it can be seen on the screens themselves.
private struct GestureHelp: View {
    private static let parts: [(title: String, rows: [(symbol: String, what: String, does: String)])] = [
        ("Trang cá nhân", [("arrow.left.and.right", "Vuốt ngang trên các bài", "Sang Reels, Story, Highlight"), ("hand.tap.fill", "Giữ một bài", "Xem trước, tải nhanh hoặc chọn"), ("square.grid.3x3.fill", "Đang chọn, vuốt ngang", "Chọn nhiều bài một lượt")]),
        ("Khi xem bài", [("arrow.up", "Kéo lên", "Tải ngay"), ("arrow.down", "Kéo xuống", "Đóng"), ("goforward.5", "Bấm đúp nửa trái, phải", "Lùi hoặc tới 5 giây"), ("plus.magnifyingglass", "Chụm hai ngón hoặc bấm đúp ảnh", "Phóng to"), ("slider.horizontal.below.rectangle", "Kéo thanh thời gian", "Tới đoạn muốn xem")]),
        ("Instagram", [("arrow.down.circle.fill", "Bấm đúp một bài", "Tải ngay"), ("pause.fill", "Giữ story", "Tạm dừng"), ("hand.tap.fill", "Bấm mép trái, phải của story", "Lùi hoặc sang story sau")]),
        ("Thư viện", [("arrow.up", "Kéo lên khi xem file", "Thông tin của file"), ("arrow.up.left.and.arrow.down.right", "Chụm hai ngón trên lưới", "Đổi cỡ ô"), ("forward.fill", "Giữ trên video", "Chạy nhanh gấp đôi"), ("heart.fill", "Bấm đúp trong màn Lướt", "Yêu thích")]),
        ("Màn Tải", [("arrow.left", "Vuốt trái một dòng đã tìm", "Xoá dòng đó"), ("hand.point.up.left.fill", "Giữ rồi kéo trang đã ghim", "Đổi thứ tự"), ("arrow.right", "Hàng đợi, vuốt phải", "Tạm dừng, tiếp tục hoặc thử lại"), ("arrow.up", "Vuốt thông báo lên", "Cất thông báo đi")]),
    ]
    var body: some View {
        List {
            ForEach(Self.parts, id: \.title) { part in
                Section(part.title) {
                    ForEach(part.rows, id: \.what) { row in
                        HStack(spacing: 16) {
                            Image(systemName: row.symbol).font(.title3.weight(.semibold)).foregroundStyle(.tint).frame(width: 32)
                            VStack(alignment: .leading, spacing: 2) { Text(row.what).font(.headline); Text(row.does).font(.subheadline).foregroundStyle(.secondary) }
                        }
                        .padding(.vertical, 3).accessibilityElement(children: .combine)
                    }
                }
            }
        }
        .readable().navigationTitle("Thao tác").navigationBarTitleDisplayMode(.inline)
    }
}

private struct NameView: View {
    @Environment(Settings.self) private var settings
    var body: some View {
        @Bindable var settings = settings
        Form {
            Section { TextField("Mẫu tên", text: $settings.now.nameTemplate, axis: .vertical).autocorrectionDisabled().textInputAutocapitalization(.never) } footer: { Text("Ví dụ: " + FileNamer.name(settings.now.nameTemplate, platform: .INSTAGRAM, username: "nasa", takenAt: 1_760_000_000, id: "C1abc", index: 0) + ".jpg") }
            Section("Chèn thêm") {
                ForEach([("{platform}", "Nền tảng"), ("{username}", "Người đăng"), ("{date}", "Ngày đăng"), ("{id}", "Mã bài"), ("{index}", "Số thứ tự")], id: \.0) { part, label in
                    Button { settings.now.nameTemplate += "_" + part } label: { LabeledContent(label, value: part) }.disabled(settings.now.nameTemplate.has(part))
                }
            }
            Button("Dùng mẫu mặc định") { settings.now.nameTemplate = FileNamer.defaultTemplate }
        }
        .readable().navigationTitle("Tên file").navigationBarTitleDisplayMode(.inline)
    }
}

private struct BackupView: View {
    @Environment(Router.self) private var router
    @Environment(Accounts.self) private var accounts
    @State private var withAccounts = false
    @State private var password = ""
    @State private var busy = false
    @State private var sharing: Shared?
    @State private var choosing = false
    @State private var waiting: Data?
    @State private var wrong = false

    var body: some View {
        Form {
            Section {
                Toggle("Kèm tài khoản đăng nhập", isOn: $withAccounts).disabled(accounts.all.isEmpty)
                if withAccounts { SecureField("Mật khẩu (từ \(Backup.minPassword) ký tự)", text: $password).textContentType(.newPassword) }
                Button { Task { await write() } } label: { HStack { Text("Tạo file sao lưu"); Spacer(); if busy { ProgressView() } } }.disabled(busy || withAccounts && password.count < Backup.minPassword)
            } header: { Text("Sao lưu") } footer: { Text(withAccounts ? "Tài khoản được khoá bằng mật khẩu này. Quên mật khẩu thì không mở lại được phần tài khoản." : "Gồm cài đặt, trang đã ghim, thông báo và lịch sử tải. Không có ảnh hay video.") }
            Section { Button("Chọn file sao lưu") { choosing = true }.disabled(busy) } header: { Text("Khôi phục") } footer: { Text("Đọc được cả file sao lưu của SaveGram trên Android. Những gì đang có không bị mất.") }
        }
        .readable().navigationTitle("Sao lưu").navigationBarTitleDisplayMode(.inline)
        .sheet(item: $sharing) { ShareSheet(urls: $0.urls).presentationDetents([.medium, .large]) }
        .fileImporter(isPresented: $choosing, allowedContentTypes: [.json, .data]) { result in
            guard case .success(let url) = result else { return }
            let open = url.startAccessingSecurityScopedResource()
            defer { if open { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url) else { return router.say("Không đọc được file", "exclamationmark.triangle.fill", bad: true) }
            Task { await read(data, nil) }
        }
        .alert(wrong ? "Sai mật khẩu" : "File có tài khoản", isPresented: Binding { waiting != nil } set: { if !$0 { waiting = nil } }, presenting: waiting) { data in
            SecureField("Mật khẩu", text: $password)
            Button("Khôi phục") { let word = password; password = ""; Task { await read(data, word) } }
            Button("Bỏ qua tài khoản") { Task { await read(data, nil, withAccounts: false) } }
            Button("Huỷ", role: .cancel) {}
        } message: { _ in Text("Nhập mật khẩu bạn đã đặt lúc sao lưu.") }
    }

    private func write() async {
        busy = true
        defer { busy = false }
        do { sharing = .init(urls: [try await Backup.write(.shared, password: withAccounts ? password : nil)]) } catch { router.say("Không tạo được file sao lưu", "exclamationmark.triangle.fill", bad: true) }
    }
    private func read(_ data: Data, _ word: String?, withAccounts: Bool = true) async {
        busy = true
        defer { busy = false }
        do {
            let new = try await Backup.read(data, .shared, password: word, withAccounts: withAccounts)
            router.logins += 1
            router.say("Đã khôi phục \(new.pages) trang, \(new.files) file, \(new.accounts) tài khoản")
        } catch let need as Backup.NeedsPassword { wrong = need.wrong; waiting = data } catch { router.say("Đây không phải file sao lưu của SaveGram", "exclamationmark.triangle.fill", bad: true) }
    }
}

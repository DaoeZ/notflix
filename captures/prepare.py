"""Inject fixtures in the disposable simulator checkout only."""
from pathlib import Path
import shutil
import sys
src = Path("tvosApp/NuvioTV/Sources")
here = Path(__file__).parent
assert not (src / "CaptureControls.swift").exists()
def insert(file, needle, replacement):
    text = file.read_text(encoding="utf-8")
    assert text.count(needle) == 1, needle
    file.write_text(text.replace(needle, replacement), encoding="utf-8")

insert(src / "Core/Auth/AuthManager.swift", "    func startQrLogin(force: Bool = false) {", '''    func startQrLogin(force: Bool = false) {
        if ProcessInfo.processInfo.environment["NF_CAPTURE"] != nil {
            qrCode = "demo"
            qrUserCode = "DEMO00"
            qrVerificationURI = "https://example.invalid"
            qrImage = QRCode.image(from: "NOTFLIX DEMO")
            qrExpiresAt = Date().addingTimeInterval(600)
            return
        }''')
app = src / "NuvioTVApp.swift"
insert(app, '            if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {', '''            if let mode = ProcessInfo.processInfo.environment["NF_CAPTURE"], ["sources", "pause", "controls", "intro"].contains(mode) {
                CaptureControls(mode: mode)
            } else if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil && ProcessInfo.processInfo.environment["NF_CAPTURE"] == nil {''')
insert(app, '            resolvedInitialScreen = true', '''            resolvedInitialScreen = true
            if prepareCapture() { return }''')
insert(app, '    private var activeAgeContext: NotflixAgeContext {', '''    private func prepareCapture() -> Bool {
        guard let mode = ProcessInfo.processInfo.environment["NF_CAPTURE"], mode != "login" else { return false }
        let profiles: [Profile] = [
            Profile(id: "1", name: "Alex"),
            Profile(id: "2", name: "Luna"),
            Profile(id: "3", name: "Dani")
        ]
        profileViewModel.applyRemoteProfiles(profiles)
        AppLocaleManager.shared.setLanguage(.spanish)
        for store in [ProfileSettings.current, ProfileSettings.store(for: "1")] {
            store.set(true, forKey: SettingsKey.backgroundTrailersEnabled)
            store.set(true, forKey: SettingsKey.trailersEnabled)
            store.set(false, forKey: SettingsKey.trailerSound)
            store.set(false, forKey: SettingsKey.trailerPreviewSound)
        }
        if mode == "profiles" {
            activeScreen = .profileSelection
            return true
        }
        ProfileSettings.setActiveProfile("1", isPrimary: true)
        activeScreen = .main
        switch mode {
        case "settings": selectedTab = .settings
        case "search": selectedTab = .search
        case "movie": openDetailsRoot(id: "tt0816692", type: "movie")
        case "series": openDetailsRoot(id: "tt0903747", type: "series")
        default: selectedTab = .home
        }
        return true
    }

    private var activeAgeContext: NotflixAgeContext {''')
shutil.copyfile(here / "CaptureControls.swift", src / "CaptureControls.swift")
shutil.copyfile(here / "CaptureUITests.swift", "tvosApp/NuvioTVUITests/CaptureUITests.swift")

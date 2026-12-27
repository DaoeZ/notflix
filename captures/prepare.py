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
insert(app, '            if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil {', '''            if let mode = ProcessInfo.processInfo.environment["NF_CAPTURE"], ["sources", "pause", "controls"].contains(mode) {
                CaptureControls(mode: mode)
            } else if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil && ProcessInfo.processInfo.environment["NF_CAPTURE"] == nil {''')
insert(app, '            resolvedInitialScreen = true', '''            resolvedInitialScreen = true
            if let mode = ProcessInfo.processInfo.environment["NF_CAPTURE"], mode != "login" {
                profileViewModel.applyRemoteProfiles([
                    Profile(id: "1", name: "Alex"),
                    Profile(id: "2", name: "Luna"),
                    Profile(id: "3", name: "Dani")
                ])
                AppLocaleManager.shared.setLanguage(.spanish)
                if mode == "profiles" {
                    activeScreen = .profileSelection
                } else {
                    selectedTab = mode == "settings" ? .settings : (mode == "search" ? .search : .home)
                    activeScreen = .main
                    if mode == "movie" || mode == "series" {
                        DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
                            self.openDetailsRoot(id: mode == "movie" ? "tt0816692" : "tt0903747",
                                                 type: mode == "movie" ? "movie" : "series")
                        }
                    }
                }
                return
            }''')
shutil.copyfile(here / "CaptureControls.swift", src / "CaptureControls.swift")
shutil.copyfile(here / "CaptureUITests.swift", "tvosApp/NuvioTVUITests/CaptureUITests.swift")

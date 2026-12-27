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
            store.set(mode == "glass" ? NotflixPresentation.glass : NotflixPresentation.standard, forKey: NotflixPresentation.styleKey)
            store.set(mode == "never" ? "never" : "normal", forKey: NotflixPresentation.openingKey)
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

# Public simulator only. Replay a reduced es-ES credits response. The images
# still come from the normal image service, through the app decoder and cache.
credits = src / "Core/TMDB/TmdbDetailsService.swift"
text = credits.read_text("utf8")
start = text.index("        guard useCredits,", text.index("    static func fetchCredits(for meta:"))
end = text.index("        func distinctNames", start)
response = '{"movie":{"cast":[{"id":10297,"name":"Matthew McConaughey","character":"Cooper","order":0,"profile_path":"/lCySuYjhXix3FzQdS4oceDDrXKI.jpg"},{"id":1813,"name":"Anne Hathaway","character":"Brand","order":1,"profile_path":"/s6tflSD20MGz04ZR2R1lZvhmC4Y.jpg"},{"id":3895,"name":"Michael Caine","character":"Professor Brand","order":2,"profile_path":"/bVZRMlpjTAO2pJK6v90buFgVbSW.jpg"},{"id":83002,"name":"Jessica Chastain","character":"Murph","order":3,"profile_path":"/lodMzLKSdrPcBry6TdoDsMN3Vge.jpg"},{"id":1893,"name":"Casey Affleck","character":"Tom","order":4,"profile_path":"/304ilSygaCRWykoBWAL67TOw8g9.jpg"},{"id":8210,"name":"Wes Bentley","character":"Doyle","order":5,"profile_path":"/voD93lzFZrr9xfAggwFcPRBi84i.jpg"},{"id":17052,"name":"Topher Grace","character":"Getty","order":6,"profile_path":"/89sF57Br5lq8nrepS7HLzJ41QD1.jpg"},{"id":851784,"name":"Mackenzie Foy","character":"Murph (10 Yrs.)","order":7,"profile_path":"/gW9BdiA9eooBWa5bzHWkV7rbTa8.jpg"},{"id":9560,"name":"Ellen Burstyn","character":"Murph (older)","order":8,"profile_path":"/zGihSIVRzwmCqilnA4PmNM4C2RT.jpg"},{"id":12074,"name":"John Lithgow","character":"Donald","order":9,"profile_path":"/ajfuBSm1HuVqFJlbTmAlza62Xxr.jpg"},{"id":58549,"name":"Bill Irwin","character":"TARS (voice)","order":10,"profile_path":"/bAV5qsljgiHQkn3QluB5clVYC13.jpg"},{"id":55411,"name":"David Gyasi","character":"Romilly","order":11,"profile_path":"/1382u2e4jiGhuDKgeK9UZtXXqfh.jpg"},{"id":1190668,"name":"Timoth\\u00e9e Chalamet","character":"Tom (15 Yrs.)","order":12,"profile_path":"/dFxpwRpmzpVfP1zjluH68DeQhyj.jpg"},{"id":1892,"name":"Matt Damon","character":"Mann","order":13,"profile_path":"/aCvBXTAR9B1qRjIRzMBYhhbm1fR.jpg"}],"crew":[{"id":525,"name":"Christopher Nolan","job":"Director","profile_path":"/xuAIuYSmsUzKlUMBFGVZaWsY3DZ.jpg"}]},"tv":{"cast":[{"id":17419,"name":"Bryan Cranston","character":"Walter White","order":0,"profile_path":"/kNyTXGkiSP8W4Gs60hF7UoxZnWN.jpg"},{"id":84497,"name":"Aaron Paul","character":"Jesse Pinkman","order":1,"profile_path":"/8Ac9uuoYwZoYVAIJfRLzzLsGGJn.jpg"},{"id":134531,"name":"Anna Gunn","character":"Skyler White","order":2,"profile_path":"/hpLIVwBH8VpxWBBCImHspVae9yP.jpg"},{"id":209674,"name":"RJ Mitte","character":"Walter White Jr.","order":3,"profile_path":"/sNPA92ZrssYhlaB1UA2pWcLD9db.jpg"},{"id":14329,"name":"Dean Norris","character":"Hank Schrader","order":4,"profile_path":"/mKRrEbsxAX3ro700HsViFArRM7l.jpg"},{"id":1217934,"name":"Betsy Brandt","character":"Marie Schrader","order":5,"profile_path":"/xAnuzyjdMbQq9L1c4JNwXL52Wm4.jpg"},{"id":59410,"name":"Bob Odenkirk","character":"Saul Goodman","order":7,"profile_path":"/rF0Lb6SBhGSTvjRffmlKRSeI3jE.jpg"},{"id":783,"name":"Jonathan Banks","character":"Mike Ehrmantraut","order":9,"profile_path":"/bswk26L13PvY4iMTwUTAsepXCLv.jpg"}],"crew":[]}}'
replacement = r"""        let resolved = (id: meta.isSeries ? 1396 : 157336, mediaType: meta.isSeries ? "tv" : "movie")
        guard (meta.id == "tt0816692" || meta.imdbId == "tt0816692" || meta.tmdbId == 157336)
           || (meta.id == "tt0903747" || meta.imdbId == "tt0903747" || meta.tmdbId == 1396) else { return nil }
        let sample = #"SAMPLE"#
        guard let decoded = (try? JSONDecoder().decode([String: TmdbCreditsResponse].self,
            from: Data(sample.utf8)))?[resolved.mediaType] else { return nil }

""".replace("SAMPLE", response)
credits.write_text(text[:start] + replacement + text[end:], "utf8")

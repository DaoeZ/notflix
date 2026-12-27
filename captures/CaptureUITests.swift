import XCTest

@MainActor
final class CaptureUITests: XCTestCase {
    private func hold(_ seconds: TimeInterval) {
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: seconds)
    }

    private func start(_ mode: String, wait: TimeInterval = 2) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["NF_CAPTURE"] = mode
        app.launchArguments = ["-AppleLanguages", "(es)", "-AppleLocale", "es_ES",
            "-nuvio.tv.settings.appearance.language", "es",
            "-nuvio.auth.skippedLogin", mode == "login" ? "NO" : "YES",
            "-nuvio.tv.device.nuvioBranding", "YES",
            "-notflix.tv.intro.enabled", mode == "intro" ? "YES" : "NO",
            "-notflix.tv.intro.sound", "NO"]
        app.launch()
        hold(wait)
        return app
    }

    private func shot(_ label: String) {
        let image = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(data: image.pngRepresentation, uniformTypeIdentifier: "public.png")
        attachment.name = "NF_" + label
        attachment.lifetime = .keepAlways
        add(attachment)
        print("NF_SHOT \(label) \(Date().timeIntervalSince1970)")
    }

    private func key(_ button: XCUIRemote.Button, _ seconds: TimeInterval = 0.85) {
        print("NF_KEY \(button.rawValue) \(Date().timeIntervalSince1970)")
        XCUIRemote.shared.press(button)
        hold(seconds)
    }

    func test00Intro() {
        let app = start("intro", wait: 4.5)
        for i in 0..<6 {
            shot("00_intro" + String(i))
            hold(0.35)
        }
        app.terminate()
    }

    func test01Login() {
        let app = start("login", wait: 0.35)
        hold(3)
        shot("02_acceso")
        key(.down)
        shot("03_acceso_opciones")
        app.terminate()
    }

    func test02ProfilesAndHome() {
        let app = start("profiles", wait: 3)
        shot("04_perfiles")
        key(.right)
        shot("05_foco")
        key(.right)
        key(.left)
        key(.left)
        key(.select, 10)
        shot("06_inicio")
        key(.down)
        key(.right)
        key(.right, 2)
        shot("07_filas")
        key(.left)
        key(.left)
        key(.left, 1.5)
        shot("08_navegacion")
        app.terminate()
    }

    func test03Film() {
        let app = start("movie", wait: 7)
        shot("09_pelicula")
        key(.right)
        key(.down, 2)
        shot("10_detalles")
        app.terminate()
    }

    func test04Series() {
        let app = start("series", wait: 7)
        shot("11_serie")
        key(.down)
        key(.down)
        key(.right, 2)
        shot("12_episodios")
        app.terminate()
    }

    func test05Search() {
        let app = start("search", wait: 5)
        shot("13_busqueda")
        key(.right)
        key(.down)
        shot("14_teclado")
        app.terminate()
    }

    func test06Settings() {
        let app = start("settings", wait: 4)
        shot("15_ajustes")
        key(.down)
        key(.down)
        key(.right)
        shot("16_preferencias")
        app.terminate()
    }

    func test07Sources() {
        let app = start("sources")
        shot("17_fuentes")
        app.terminate()
    }

    func test08Controls() {
        let app = start("controls", wait: 3)
        shot("18_reproductor")
        key(.down)
        key(.right)
        shot("19_controles")
        app.terminate()
    }

    func test09Pause() {
        let app = start("pause", wait: 4)
        shot("20_pausa")
        app.terminate()
    }
}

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
        let app = start("intro", wait: 0.1)
        let started = app.buttons["intro.skip"].waitForExistence(timeout: 12)
        print("NF_SHOT intro_started=\(started)")
        for i in 0..<7 {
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
        key(.select, 2)
        let hero = app.buttons["home.billboard.play"]
        let mounted = hero.waitForExistence(timeout: 20)
        hold(1.4)
        shot("06_inicio")
        print("NF_SHOT hero_visible=\(mounted && hero.isHittable)")
        let initialTitle = mounted ? hero.label.components(separatedBy: ", ").last : nil
        hold(5)
        shot("21_banner")
        hold(6)
        shot("22_rotacion")
        if mounted && hero.isHittable, let initialTitle {
            let changed = hero.label.components(separatedBy: ", ").last != initialTitle
            print("NF_SHOT rotated=\(changed)")
            if !changed {
                hold(5)
                shot("43_espera")
                XCTAssertNotEqual(hero.label.components(separatedBy: ", ").last, initialTitle)
            }
        }
        if !mounted || !hero.isHittable {
            key(.up, 2)
            shot("23_recuperacion")
        }
        key(.left, 2)
        shot("24_anterior")
        hold(6)
        shot("25_portada")
        key(.right, 1)
        let details = app.buttons["home.billboard.info"]
        XCTAssertTrue(details.exists && details.hasFocus)
        shot("49_info")
        key(.left, 1)
        key(.down, 1.8)
        shot("07_filas")
        let nav = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "notflix.header.")).firstMatch
        print("NF_SHOT header_visible=\(nav.exists)")
        let play = app.buttons["home.preview.play"]
        print("NF_SHOT preview_visible=\(play.waitForExistence(timeout: 4) && play.isHittable)")
        hold(6)
        shot("26_tarjeta")
        XCTAssertTrue(play.exists)
        XCTAssertTrue(app.buttons["home.preview.hide"].exists)
        XCTAssertTrue(nav.exists)
        key(.down, 1.1)
        shot("27_acciones")
        let info = app.buttons["home.preview.info"]
        print("NF_SHOT down_play=\(play.exists && play.hasFocus)")
        XCTAssertTrue(play.exists && play.hasFocus)
        key(.right, 1.2)
        shot("44_info")
        print("NF_SHOT right_info=\(info.exists && info.hasFocus)")
        XCTAssertTrue(info.exists && info.hasFocus)
        key(.right, 1.2)
        shot("28_lista")
        key(.right, 1.2)
        shot("29_visto")
        key(.right, 0.75)
        shot("50_sonido")
        key(.right, 0.75)
        shot("51_ocultar")
        key(.left, 0.4)
        key(.left, 0.4)
        key(.down, 2.4)
        shot("08_navegacion")
        hold(4)
        shot("30_segunda")
        key(.up, 2)
        key(.up, 2)
        shot("31_regreso")
        key(.down, 0.3)
        key(.right, 0.2)
        key(.right, 2)
        shot("39_rapido")
        key(.up, 1)
        key(.down, 2)
        shot("40_origen")
        key(.down, 1)
        if play.exists && play.hasFocus { key(.right, 1) }
        if info.exists && info.hasFocus {
            key(.select, 6)
            shot("41_ficha")
            key(.menu, 3)
            shot("42_retorno")
        }
        key(.menu, 1)
        let home = app.buttons["notflix.header.Home"]
        if !home.hasFocus { key(.menu, 1) }
        shot("52_barra")
        print("NF_SHOT header_focus=\(home.hasFocus)")
        XCTAssertTrue(home.hasFocus)
        if home.hasFocus {
            key(.right, 1)
            let search = app.buttons["notflix.header.Search"]
            print("NF_SHOT search_focus=\(search.hasFocus)")
            XCTAssertTrue(search.hasFocus)
            if search.hasFocus {
                key(.select, 2)
                shot("53_buscar")
                key(.menu, 1)
                shot("54_volver")
                XCTAssertEqual(app.state, .runningForeground)
                XCTAssertTrue(home.waitForExistence(timeout: 4) && home.hasFocus)
                XCTAssertTrue(hero.waitForExistence(timeout: 4) && hero.isHittable)
                print("NF_SHOT header_return=\(app.state == .runningForeground && home.hasFocus && hero.isHittable)")
            }
        }
        app.terminate()
    }

    func test02bGlass() {
        let app = start("glass", wait: 7)
        shot("45_cristal")
        key(.down, 2.4)
        shot("46_panoramica")
        hold(5)
        shot("47_video")
        print("NF_SHOT glass_visible=\(app.buttons["home.preview.play"].exists)")
        XCTAssertTrue(app.buttons["home.preview.play"].exists)
        app.terminate()
    }

    func test02cNoExpansion() {
        let app = start("never", wait: 7)
        key(.down, 3)
        shot("48_poster")
        let poster = app.buttons.matching(NSPredicate(
            format: "(identifier BEGINSWITH %@ OR identifier BEGINSWITH %@) AND hasFocus == true", "poster-card-", "home.poster."
        )).firstMatch
        XCTAssertTrue(poster.waitForExistence(timeout: 4), "Down must leave the billboard")
        XCTAssertFalse(app.buttons["home.preview.play"].exists)
        app.terminate()
    }

    func test03Film() {
        let app = start("movie", wait: 2)
        shot("09_pelicula")
        hold(8)
        shot("32_avance")
        hold(5)
        shot("33_cine")
        key(.right)
        key(.down, 3)
        shot("10_detalles")
        key(.right, 1.5)
        shot("34_reparto")
        key(.down, 2)
        shot("35_relacionadas")
        app.terminate()
    }

    func test04Series() {
        let app = start("series", wait: 2)
        shot("11_serie")
        hold(9)
        shot("36_avance")
        key(.down)
        key(.down)
        key(.right, 2)
        shot("12_episodios")
        key(.down, 2)
        shot("37_actores")
        key(.down, 2)
        shot("38_creditos")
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

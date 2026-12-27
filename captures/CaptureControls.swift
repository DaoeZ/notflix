import SwiftUI

// Component gallery. No player session, source resolution or signed-in account.
struct CaptureControls: View {
    let mode: String
    @StateObject private var model = PlayerViewModel()
    @State private var intro = false
    @State private var menu = false
    @State private var control: PlayerControlFocus?
    var body: some View {
        GeometryReader { proxy in
            ZStack {
                Color.black
                if mode == "intro" {
                    if intro { NotflixLaunchCover { intro = false } }
                } else if mode == "sources" {
                    StreamListPreview(style: StreamListStyle(), showAddonLogo: true, width: proxy.size.width)
                } else {
                    AsyncImage(url: URL(string: "https://images.metahub.space/background/medium/tt0816692/img")) { image in
                        image.resizable().scaledToFill()
                    } placeholder: {
                        NotflixLoginBackground()
                    }
                    .frame(width: proxy.size.width, height: proxy.size.height).clipped()
                    if mode == "pause" {
                        PauseOverlayView(title: "Interstellar", episodeLine: nil, year: 2014,
                            description: "Un equipo de exploradores atraviesa un agujero de gusano en busca de un nuevo hogar para la humanidad.",
                            cast: ["Matthew McConaughey", "Anne Hathaway", "Jessica Chastain"], logoURL: nil)
                    } else {
                        PlayerControls(viewModel: model, didReportPlaybackStarted: true,
                                       isQuickMenuPresented: $menu, requestedFocus: $control)
                    }
                }
            }
        }
        .ignoresSafeArea()
        .onAppear {
            if mode == "intro" {
                DispatchQueue.main.asyncAfter(deadline: .now() + 5) { intro = true }
                return
            }
            model.activeMeta = NuvioMeta(id: "tt0816692", name: "Interstellar", type: "movie")
            model.time = PlayerTime(current: 2850, duration: 10140)
            model.status = .playing
            model.revealControls()
            model.scheduleControlsHide(after: 60)
        }
        .onDisappear { model.shutdown() }
    }
}

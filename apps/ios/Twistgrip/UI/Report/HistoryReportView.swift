import SwiftData
import SwiftUI
import TwistgripRides

/// What goes in the report of the active bike's history. Android's `report/HistoryReportScreen.kt`; the board is
/// `design/mockups/2026-12-history-report`.
struct HistoryReportView: View {
    @Environment(BikeModel.self) private var bike
    @Environment(Recorder.self) private var recorder
    @Environment(\.modelContext) private var context
    @AppStorage(Prefs.riderName) private var riderName = ""
    @State private var history: BikeHistory?
    /// The bike for the top of the first page, where it can be drawn.
    @State private var portrait: SharedBike.Still?
    @State private var painted = false
    @State private var pick = ReportChoice()
    @State private var pdf: ReportPDF?
    @State private var ready = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "History report", subtitle: "Made on this phone. Nothing is sent anywhere until you share it.")
                if let h = history { choices(h) } else { ProgressView().tint(Pal.tx3).frame(maxWidth: .infinity, minHeight: 320) }
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $ready) { if let pdf { ReportReadyView(pdf: pdf) } }
        .task(id: bike.bikes.active?.key) { await read() }
    }

    @ViewBuilder private func choices(_ h: BikeHistory) -> some View {
        GroupSection(title: "What goes in") {
            PictureSwitch(title: "Odometer over time", detail: h.readings.isEmpty ? "No readings yet" : "From the bike", on: $pick.odometer, has: !h.readings.isEmpty)
            RowDivider()
            PictureSwitch(title: "Services", detail: h.services.isEmpty ? "None logged yet" : "\(h.services.count) logged", on: $pick.services, has: !h.services.isEmpty)
            RowDivider()
            PictureSwitch(title: "Fuel economy", detail: h.kmPerLitre == nil ? "Needs two full tanks, logged one after the other" : "From \(h.fillUps) fill-up\(h.fillUps == 1 ? "" : "s")",
                          on: $pick.economy, has: h.kmPerLitre != nil)
            RowDivider()
            PictureSwitch(title: "Tyres, repairs and parts", detail: h.spending.isEmpty ? "None added yet" : "\(h.spending.count) expense\(h.spending.count == 1 ? "" : "s"), with amounts",
                          on: $pick.spending, has: !h.spending.isEmpty)
            RowDivider()
            PictureSwitch(title: "Your name", detail: h.owner.isEmpty ? "Not set" : h.owner, on: $pick.name, has: !h.owner.isEmpty)
        }
        GroupSection(title: "Always left out") { ListRow(title: "Routes, places, speeds and crash checks") }
        Button("Make the PDF") { make(h) }
            .buttonStyle(PrimaryButtonStyle()).disabled(!pick.says(h)).opacity(pick.says(h) ? 1 : 0.4)
            .accessibilityIdentifier("report-make")
        CareNote("Amounts and the name start off. Insurance is never in it. If there are gaps, the report says so.")
    }

    private func make(_ h: BikeHistory) {
        pdf = ReportPDF(h, pick, bike: portrait, painted: painted)
        ready = true
    }

    private func read() async {
        history = nil
        let shared = SharedBike(nil, of: bike)
        let key = bike.bikes.active?.key, name = bike.profile.name, owner = riderName, care = bike.upkeep.care, store = context.container
        let odo = bike.upkeep.odo.map { BikeHistory.Reading(at: $0.at, km: $0.km) }
        let service = care.serviceAt.flatMap { at in care.serviceKm.map { BikeHistory.Reading(at: at, km: $0) } }
        let recording = recorder.current?.persistentModelID
        let h = await Task.detached {
            BikeHistory.read(bike: key, name: name, owner: owner, odo: odo, lastService: service, except: recording, store: store)
        }.value
        let still = await shared.still(.show)
        guard !Task.isCancelled else { return }
        (portrait, painted) = (still, shared.painted)
        history = h
        #if DEBUG
        if LaunchArgs.has("-reportAll") { pick.spending = true; pick.name = true }
        if LaunchArgs.has("-openReportReady"), !ready {
            make(h)
            if let pdf, let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
                try? pdf.data.write(to: docs.appendingPathComponent(pdf.name))
            }
        }
        #endif
    }
}

/// The finished pages, to share or save.
struct ReportReadyView: View {
    let pdf: ReportPDF
    @State private var pages: [UIImage] = []
    @State private var file: ReportFile?
    @State private var saving = false
    @State private var said: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.s20) {
                ScreenHeader(title: "History report", subtitle: "\(pdf.count) page\(pdf.count == 1 ? "" : "s") · \(pdf.made.text)")
                VStack(spacing: Space.s12) {
                    ForEach(0..<pdf.count, id: \.self) { i in
                        ZStack {
                            Color.white
                            if i < pages.count { Image(uiImage: pages[i]).resizable().interpolation(.high) }
                        }
                        .aspectRatio(ReportPDF.size, contentMode: .fit)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .containerRelativeFrame(.horizontal) { w, _ in w * 0.78 }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("Page \(i + 1) of the report")
                        .accessibilityValue(pdf.words(i))
                        .accessibilityAddTraits(.isImage)
                        .accessibilityIdentifier("report-page-\(i + 1)")
                    }
                }
                .frame(maxWidth: .infinity)
                VStack(spacing: Space.s12) {
                    if let file {
                        ShareLink(item: file, preview: SharePreview("History report")) { Text("Share") }
                            .buttonStyle(PrimaryButtonStyle()).accessibilityIdentifier("report-share")
                        Button("Save to this phone") { saving = true }
                            .buttonStyle(SecondaryButtonStyle()).accessibilityIdentifier("report-save")
                    }
                    if let said { Text(said).font(TGFont.body).foregroundStyle(Pal.tx1).frame(maxWidth: .infinity, alignment: .leading).accessibilityIdentifier("report-said") }
                }
                CareNote("A shared file is a copy. Changing the logbook later doesn't change it.")
            }
            .padding(.horizontal, Space.s20)
            .pageEnd()
        }
        .scrollIndicators(.hidden)
        .background(Pal.bg0)
        .toolbarBackground(Pal.bg0, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .task {
            guard file == nil else { return }
            file = ReportFile(name: pdf.name, data: pdf.data)
            for i in 0..<pdf.count { pages.append(pdf.picture(i)); await Task.yield() }
        }
        .fileExporter(isPresented: $saving, document: file.map { SavedPDF(data: $0.data) }, contentType: .pdf, defaultFilename: pdf.name) { result in
            let text: String
            switch result {
            case .success: text = "Saved."
            case .failure: text = "Couldn't save it. Is there room on this phone?"
            }
            said = text
            AccessibilityNotification.Announcement(text).post()
        }
    }
}

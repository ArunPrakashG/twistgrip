import PhotosUI
import SwiftUI
import TwistgripProtocol
import UIKit

/// One group: starting or joining its ride, how everyone rode, the rides so far, inviting, and its riders.
struct GroupView: View {
    let id: String
    @Environment(GroupAccount.self) private var account
    @Environment(GroupRide.self) private var ride
    @Environment(\.dismiss) private var dismiss
    @State private var group: GroupAPI.Group?
    @State private var scores: [GroupAPI.Score] = []
    @State private var past: [GroupAPI.PastRide] = []
    @State private var picture: UIImage?
    @State private var pick: PhotosPickerItem?
    @State private var error: String?
    @State private var said: String?
    @State private var busy = false
    @State private var editing = false
    @State private var title = ""
    @State private var about = ""
    @State private var selected: String?
    /// Who or what is being reported: a rider's id, or "group".
    @State private var reporting: String?
    @State private var reason = ""
    @State private var confirm: Confirm?
    @State private var share: Shared?
    @State private var qr: Shared?
    @State private var code: Shared?
    @State private var live = false

    private struct Shared: Identifiable { let id: String }

    /// Something that can't be undone from here, asked about first.
    private struct Confirm {
        let title, detail, button: String
        let work: () async throws -> Void
    }

    var body: some View {
        GroupPage(title: group?.title ?? "Group", error: error, said: said) {
            if let g = group { page(g) }
        }
        .navigationTitle("")
        .navigationDestination(isPresented: $live) { LiveRideView() }
        .task { await load() }
        .onChange(of: live) { _, open in if !open { Task { await load() } } }
        .refreshable { await load() }
        .onChange(of: pick) { _, item in if let item { setPicture(item) } }
        .sheet(item: $share) { ShareSheet(text: $0.id).presentationDetents([.medium, .large]) }
        .sheet(item: $qr) { InviteQR(title: group?.title ?? "", link: $0.id) }
        .sheet(item: $code) { InviteCode(title: group?.title ?? "", code: $0.id) }
        .confirmationDialog(confirm?.title ?? "", isPresented: Binding(get: { confirm != nil }, set: { if !$0 { confirm = nil } }),
                            titleVisibility: .visible, presenting: confirm) { c in
            Button(c.button, role: .destructive) { act(c.work) }
        } message: { Text($0.detail) }
    }

    @ViewBuilder private func page(_ g: GroupAPI.Group) -> some View {
        header(g)
        VStack(alignment: .leading, spacing: Space.s12) {
            Text(g.liveSession == nil ? "Everyone taps in before setting off. You're the front rider unless you hand it over."
                 : "A ride is going now. Your position stays on the server only while you're riding, and others see your speed, status and distance, not where you are.")
                .font(TGFont.archivo(13)).foregroundStyle(Pal.tx3)
            Button(g.liveSession == nil ? "Start a group ride" : "Join the ride") { goRide(g) }
                .buttonStyle(PrimaryButtonStyle()).disabled(busy)
                .accessibilityIdentifier("group-ride")
        }
        .card()
        if !scores.isEmpty { efficiency }
        if !past.isEmpty {
            GroupSection(title: "Rides together") {
                ForEach(Array(past.enumerated()), id: \.element.id) { i, r in
                    if i > 0 { RowDivider() }
                    NavigationLink { PastRideView(group: id, ride: r) { await load() } } label: {
                        ListRow(title: PastRideView.day(r.start), detail: ridersText(Set(r.riders.map(\.user)).count)) {
                            Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        if g.manages { invite }
        riders(g)
        thisGroup(g)
    }

    // MARK: Its parts

    @ViewBuilder private func header(_ g: GroupAPI.Group) -> some View {
        HStack(spacing: Space.s12) {
            if g.manages {
                PhotosPicker(selection: $pick, matching: .images) { GroupPicture(title: g.title, image: picture, size: 56) }
                    .accessibilityLabel("Change the group's picture")
            } else {
                GroupPicture(title: g.title, image: picture, size: 56)
            }
            VStack(alignment: .leading, spacing: Space.s4) {
                Text([g.description, ridersText(g.memberCount)].filter { !$0.isEmpty }.joined(separator: g.description.hasSuffix(".") ? " " : ". ") + ".")
                    .font(TGFont.bodyS).foregroundStyle(Pal.tx2)
                if g.manages {
                    Button("Edit title and description") { (title, about) = (g.title, g.description); editing.toggle() }
                        .font(TGFont.bodyS).foregroundStyle(Pal.volt)
                }
            }
        }
        if editing {
            VStack(spacing: Space.s8) {
                GroupField(hint: "Group title", text: $title, max: 60, id: "group-edit-title")
                GroupField(hint: "Description", text: $about, max: 280, lines: 2, id: "group-edit-description")
                HStack(spacing: Space.s8) {
                    Button("Cancel") { editing = false }.buttonStyle(SecondaryButtonStyle())
                    Button("Save") {
                        let (t, d) = (title.trimmingCharacters(in: .whitespaces), about.trimmingCharacters(in: .whitespacesAndNewlines))
                        editing = false
                        act { try await account.api.edit(id, title: t, description: d) }
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }

    private var efficiency: some View {
        // Named only when it tells rows apart: a rider has one row for each model they rode.
        let models = Set(scores.map(\.model)).count > 1
        return GroupSection(title: "Efficiency on group rides") {
            ForEach(Array(scores.enumerated()), id: \.offset) { i, s in
                if i > 0 { RowDivider() }
                ListRow(title: s.name + (s.user == account.userID ? " (you)" : ""),
                        detail: ["\(Int(s.km.rounded())) km", "\(s.rides) \(s.rides == 1 ? "ride" : "rides")"].joined(separator: ", ")
                            + (models ? ", \(Models.byID(s.model).shortName)" : "") + (s.provisional ? ", provisional" : "")) {
                    Text(s.score.map(String.init) ?? "–").font(TGFont.button).monospacedDigit().foregroundStyle(Pal.tx1)
                }
                .accessibilityElement(children: .combine)
            }
        }
    }

    private var invite: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("Invite").labelStyle()
            HStack(spacing: Space.s8) {
                Button("Share a link") { act(reload: false) { share = Shared(id: try await account.api.newLink(id)) } }
                Button("QR code") { act(reload: false) { qr = Shared(id: try await account.api.newLink(id)) } }
            }
            .buttonStyle(SecondaryButtonStyle()).disabled(busy)
            Button("Get a code to read out") { act(reload: false) { code = Shared(id: try await account.api.newCode(id)) } }
                .buttonStyle(SecondaryButtonStyle()).disabled(busy)
            HStack(alignment: .firstTextBaseline) {
                Text("Links and QR codes work for 30 days, a short code for 24 hours.").foregroundStyle(Pal.tx3)
                Spacer()
                Button("Turn off old invites") { act("Old links and codes no longer work", reload: false) { try await account.api.turnOffLinks(id) } }.foregroundStyle(Pal.volt)
                    .frame(minHeight: 44)
            }
            .font(TGFont.archivo(13))
        }
    }

    private func riders(_ g: GroupAPI.Group) -> some View {
        GroupSection(title: "Riders") {
            ForEach(Array(g.members.enumerated()), id: \.element.id) { i, m in
                let me = m.id == account.userID
                if i > 0 { RowDivider() }
                Button { selected = selected == m.id ? nil : m.id; reporting = nil } label: {
                    ListRow(title: m.name + (me ? " (you)" : "")) {
                        if m.role != "member" { Text(m.role.capitalized).font(TGFont.archivo(13)).foregroundStyle(Pal.tx3) }
                    }
                }
                .buttonStyle(.plain).allowsHitTesting(!me).accessibilityRemoveTraits(me ? .isButton : [])
                if selected == m.id { memberActions(g, m) }
            }
        }
    }

    @ViewBuilder private func memberActions(_ g: GroupAPI.Group, _ m: GroupAPI.Member) -> some View {
        if reporting == m.id { reportBox(user: m.id) } else {
            HStack(spacing: Space.s8) {
                Button("Block") {
                    ask("Block \(m.name)?", "You won't see each other's rides or scores in any group. They aren't told. You can unblock them on the Groups page.", "Block") {
                        try await account.api.block(m.id); said = "Blocked"; selected = nil
                    }
                }
                Button("Report") { reporting = m.id; reason = "" }
            }
            .buttonStyle(SecondaryButtonStyle())
            if g.manages, m.role != "owner" {
                HStack(spacing: Space.s8) {
                    if g.role == "owner" {
                        Button(m.role == "admin" ? "Remove admin" : "Make admin") {
                            act { try await account.api.setRole(m.role == "admin" ? "member" : "admin", of: m.id, in: id) }
                        }
                    }
                    Button("Remove") {
                        ask("Remove \(m.name)?", "They'll need a new link to come back.", "Remove") { try await account.api.remove(m.id, from: id); selected = nil }
                    }
                    .buttonStyle(SecondaryButtonStyle(color: Pal.red))
                }
                .buttonStyle(SecondaryButtonStyle())
            }
        }
    }

    private func reportBox(user: String?) -> some View {
        VStack(spacing: Space.s8) {
            GroupField(hint: "What's wrong?", text: $reason, max: 500, lines: 2, id: "report-reason")
            HStack(spacing: Space.s8) {
                Button("Cancel") { reporting = nil }.buttonStyle(SecondaryButtonStyle())
                Button("Send report") {
                    let r = reason.trimmingCharacters(in: .whitespacesAndNewlines)
                    reporting = nil
                    act("Thanks. We'll look at it.", reload: false) { try await account.api.report(group: id, user: user, reason: r) }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
    }

    private func thisGroup(_ g: GroupAPI.Group) -> some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("This group").labelStyle()
            if reporting == "group" { reportBox(user: nil) }
            else { Button("Report this group") { reporting = "group"; reason = "" }.buttonStyle(SecondaryButtonStyle()) }
            Button("Leave group") {
                ask("Leave \(g.title)?", (g.role == "owner" ? "The group passes to another rider. " : "") + "Your rides in it stay until you remove them.", "Leave") {
                    try await account.api.leave(id); dismiss()
                }
            }
            .buttonStyle(SecondaryButtonStyle())
            if g.role == "owner" {
                Button("Delete group") {
                    ask("Delete \(g.title)?", "This removes the group for everyone. Each rider keeps their own rides.", "Delete") { try await account.api.delete(id); dismiss() }
                }
                .buttonStyle(SecondaryButtonStyle(color: Pal.red))
            }
        }
    }

    // MARK: Doing it

    private func ask(_ title: String, _ detail: String, _ button: String, _ work: @escaping () async throws -> Void) {
        confirm = Confirm(title: title, detail: detail, button: button, work: work)
    }

    private func act(_ work: @escaping () async throws -> Void) { act(nil, reload: true, work) }

    private func act(_ done: String? = nil, reload: Bool = true, _ work: @escaping () async throws -> Void) {
        busy = true
        error = nil
        said = nil
        Task {
            do {
                try await work()
                if let done { said = done }
                if reload { await load() }
            } catch { self.error = error.say }
            busy = false
        }
    }

    private func goRide(_ g: GroupAPI.Group) {
        act(reload: false) {
            let s: String
            if let going = g.liveSession { try await account.api.joinRide(going); s = going }
            else {
                do { s = try await account.api.startRide(id) } catch {
                    await load()        // someone else may have just started it
                    throw error
                }
            }
            ride.begin(session: s, groupID: id, title: g.title)
            live = true
        }
    }

    private func load() async {
        do {
            let g = try await account.api.group(id)
            group = g
            scores = try await account.api.scores(id)
            past = try await account.api.pastRides(id)
            if g.hasAvatar { picture = UIImage(data: try await account.api.avatar(id)) }
        } catch let e as APIError where e.status == 404 {
            dismiss()       // removed from the group, or it was deleted, while this was open
        } catch is CancellationError {
        } catch let e as URLError where e.code == .cancelled {
        } catch { self.error = error.say }
    }

    /// Centre-cropped and small: the server takes up to 256 KB.
    private func setPicture(_ item: PhotosPickerItem) {
        pick = nil
        act("Picture updated") {
            guard let d = try await item.loadTransferable(type: Data.self), let src = UIImage(data: d) else { throw APIError(status: 415, code: "bad_image") }
            let scale = 256 / min(src.size.width, src.size.height)
            let size = CGSize(width: src.size.width * scale, height: src.size.height * scale)
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            let small = UIGraphicsImageRenderer(size: CGSize(width: 256, height: 256), format: format).image { _ in
                src.draw(in: CGRect(origin: CGPoint(x: (256 - size.width) / 2, y: (256 - size.height) / 2), size: size))
            }
            guard let jpeg = small.jpegData(compressionQuality: 0.8) else { throw APIError(status: 415, code: "bad_image") }
            try await account.api.setAvatar(id, jpeg)
        }
    }
}

/// One of the group's rides: who came, how far, and each one's route without its ends.
struct PastRideView: View {
    let group: String
    let ride: GroupAPI.PastRide
    let changed: () async -> Void
    @Environment(GroupAccount.self) private var account
    @Environment(\.dismiss) private var dismiss
    @State private var shown: String?
    @State private var route: [[Double]]?
    @State private var error: String?
    @State private var confirm = false

    static func day(_ d: Date) -> String { d.formatted(.dateTime.weekday(.wide).day().month(.wide)) }

    var body: some View {
        GroupPage(title: Self.day(ride.start), error: error) {
            GroupSection(title: "Riders") {
                ForEach(Array(ride.riders.enumerated()), id: \.element.id) { i, r in
                    if i > 0 { RowDivider() }
                    Button { show(r) } label: {
                        ListRow(title: r.name + (r.user == account.userID ? " (you)" : ""), detail: "\(Int(r.km.rounded())) km, \(Fmt.duration(Double(r.durationS)))") {
                            Image(systemName: shown == r.id ? "chevron.up" : "chevron.down").foregroundStyle(Pal.tx3)
                        }
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint("Shows the route")
                    if shown == r.id, let route {
                        if route.count < 2 { GroupNote("Too short to show. The first and last kilometre of everyone's ride stay private.") }
                        else { RouteLine(points: route).stroke(Pal.volt, style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round)).frame(height: 220).padding(Space.s12) }
                    }
                }
            }
            if ride.riders.contains(where: { $0.user == account.userID }) {
                Button("Remove my ride from this group") { confirm = true }.buttonStyle(SecondaryButtonStyle(color: Pal.red))
            }
        }
        .navigationTitle("")
        .confirmationDialog("Remove your ride?", isPresented: $confirm, titleVisibility: .visible) {
            Button("Remove", role: .destructive) {
                Task {
                    do { try await account.api.removeMyRide(group, ride.session); await changed(); dismiss() } catch { self.error = error.say }
                }
            }
        } message: { Text("This takes your ride out of the group for good. It stays in your own history.") }
    }

    private func show(_ r: GroupAPI.PastRide.Rider) {
        route = nil
        shown = shown == r.id ? nil : r.id
        guard shown != nil else { return }
        Task {
            do {
                let pts = try await account.api.route(group, ride.session, r)
                if shown == r.id { route = pts }
            } catch { self.error = error.say }
        }
    }
}

/// The shared part of a ride, as a line with no map underneath.
private struct RouteLine: Shape {
    let points: [[Double]]
    func path(in rect: CGRect) -> Path {
        let k = cos(points[0][0] * .pi / 180)
        let xs = points.map { $0[1] * k }, ys = points.map { $0[0] }
        let (w, h) = (xs.max()! - xs.min()!, ys.max()! - ys.min()!)
        let scale = min(rect.width / max(w, 1e-6), rect.height / max(h, 1e-6))
        var p = Path()
        p.addLines(zip(xs, ys).map { x, y in
            CGPoint(x: rect.midX + (x - xs.min()! - w / 2) * scale, y: rect.midY - (y - ys.min()! - h / 2) * scale)
        })
        return p
    }
}

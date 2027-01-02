import SwiftUI

/// Your groups. The first time, what a group sees and a name; with an invite link, the group it's from.
struct GroupsView: View {
    @Environment(GroupAccount.self) private var account
    @Environment(BikeModel.self) private var bike
    @Environment(GroupUploads.self) private var uploads
    @State private var groups: [GroupAPI.Summary]?
    @State private var blocked: [GroupAPI.Blocked] = []
    @State private var pictures: [String: UIImage] = [:]
    @State private var invite: GroupAPI.Invite?
    @State private var error: String?
    @State private var busy = false
    @State private var form: Form?
    @State private var title = ""
    @State private var about = ""
    @State private var link = ""
    @State private var name = ""
    @State private var confirmDelete = false
    @State private var open: String?

    private enum Form { case new, join, rename }

    var body: some View {
        GroupPage(title: "Groups", subtitle: account.exists ? nil : "Ride together and compare efficiency on group rides. No email or sign-in.", error: error) {
            if account.exists { list } else { first }
        }
        .navigationTitle("")
        .navigationDestination(item: $open) { GroupView(id: $0) }
        .onAppear { name = account.riderName }
        .task(id: [account.exists ? "in" : "out", open ?? ""]) { await load() }
        .task(id: [account.exists ? "in" : "out", account.invite ?? ""]) { await loadInvite() }
        .refreshable { await load() }
        .confirmationDialog("Delete your group account?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete", role: .destructive) { act { try await account.delete(); groups = nil; blocked = [] } }
        } message: { Text("You leave every group, and your group rides go from them.") }
    }

    // MARK: The first time

    @ViewBuilder private var first: some View {
        VStack(alignment: .leading, spacing: Space.s8) {
            Text("Your name").labelStyle()
            nameField.submitLabel(.continue).onSubmit(create)
        }
        GroupSection(title: "What your group sees") {
            sees("On a group ride", "Your speed, status and how far away you are")
            RowDivider()
            sees("Afterwards", "Distance, time, score, and the route without its first and last km")
            RowDivider()
            sees("Never", "Your solo rides, or where you are on a map")
        }
        VStack(alignment: .leading, spacing: Space.s12) {
            Button(busy ? "Setting up…" : "Continue", action: create)
            .buttonStyle(PrimaryButtonStyle())
            .disabled(busy || blank(name))
            .opacity(blank(name) ? 0.5 : 1)
            .accessibilityIdentifier("account-create")
            Text("The ride's readings and route go to Twistgrip's server. By continuing you accept the [terms](https://twistgrip.arunprakashg.com/terms/) and [privacy policy](https://twistgrip.arunprakashg.com/privacy/).")
                .font(TGFont.caption).foregroundStyle(Pal.tx3).tint(Pal.volt)
        }
    }

    private func sees(_ when: String, _ what: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.s12) {
            Text(when).font(TGFont.bodyS).foregroundStyle(Pal.tx3).fixedSize()
            Text(what).font(TGFont.archivo(15, weight: 600)).foregroundStyle(Pal.tx1).multilineTextAlignment(.trailing)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(.vertical, Space.s4)
        .accessibilityElement(children: .combine)
    }

    private var nameField: some View {
        GroupField(hint: "Your name", text: $name, max: 40, id: "account-name")
            .textContentType(.name)
            .onChange(of: name) { _, v in let t = GroupAccount.typed(v); if t != v { name = t } }
    }

    // MARK: With an account

    @ViewBuilder private var list: some View {
        if let invite {
            GroupSection(title: "Invited") {
                HStack(spacing: Space.s12) {
                    GroupPicture(title: invite.title)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(invite.title).font(TGFont.button).foregroundStyle(Pal.tx1)
                        Text(ridersText(invite.memberCount)).font(TGFont.caption).foregroundStyle(Pal.tx3)
                    }
                }
                HStack(spacing: Space.s8) {
                    Button("Not now") { account.invite = nil }.buttonStyle(SecondaryButtonStyle())
                    Button("Join") { join(account.invite ?? "") }.buttonStyle(PrimaryButtonStyle()).disabled(busy)
                }
            }
        }
        if let groups {
            if groups.isEmpty {
                if invite == nil { GroupNote("No groups yet. Start one, or join with a link or code from someone in it.") }
            } else {
                GroupSection(title: "Your groups") {
                    ForEach(Array(groups.enumerated()), id: \.element.id) { i, g in
                        if i > 0 { RowDivider() }
                        Button { open = g.id } label: {
                            HStack(spacing: Space.s12) {
                                GroupPicture(title: g.title, image: pictures[g.id], size: 40)
                                ListRow(title: g.title, detail: ridersText(g.memberCount)) { Image(systemName: "chevron.right").foregroundStyle(Pal.tx3) }
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        VStack(spacing: Space.s8) {
            if form == .new {
                GroupField(hint: "Group title", text: $title, max: 60, id: "group-title")
                GroupField(hint: "What's the group about? (optional)", text: $about, max: 280, lines: 2, id: "group-description")
                formButtons("Create", ready: !blank(title)) {
                    let g = try await account.api.create(title: trim(title), description: trim(about))
                    (title, about) = ("", "")
                    open = g.id
                }
            } else {
                Button("New group") { form = .new }.buttonStyle(SecondaryButtonStyle())
            }
            if form == .join {
                GroupField(hint: "Paste a link or type a code", text: $link, max: 300, id: "join-link")
                    .textInputAutocapitalization(.characters).autocorrectionDisabled()
                formButtons("Join", ready: !inviteCode(link).isEmpty) {
                    open = try await account.api.join(inviteCode(link)).id
                    link = ""
                }
            } else {
                Button("Join with a link or code") { form = .join }.buttonStyle(SecondaryButtonStyle())
            }
        }
        if form == .rename {
            VStack(alignment: .leading, spacing: Space.s8) {
                Text("Your name").labelStyle()
                nameField
                formButtons("Save", ready: !blank(name)) {
                    account.riderName = trim(name)
                    bike.ble.sendRiderName(account.riderName)
                    if await !account.syncName() { error = "Saved on this phone. Your groups see it once you're online." }
                }
            }
        } else {
            GroupSection(title: "Your name") {
                Button { name = account.riderName; form = .rename } label: {
                    ListRow(title: account.riderName, detail: bike.profile.clusterFeatures ? "Your groups and your cluster show it" : "Your groups see it", systemImage: "pencil") {
                        Image(systemName: "chevron.right").foregroundStyle(Pal.tx3)
                    }
                }
                .buttonStyle(.plain)
                RowDivider()
                Button { confirmDelete = true } label: {
                    HStack(spacing: Space.s12) {
                        Image(systemName: "trash").dynamicTypeSize(...DynamicTypeSize.xLarge).frame(width: 24)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Delete group account").font(TGFont.body)
                            Text("Leaves every group. Your rides on this phone stay.").font(TGFont.caption).foregroundStyle(Pal.tx3)
                        }
                    }
                    .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .foregroundStyle(Pal.red)
            }
        }
        if !blocked.isEmpty {
            GroupSection(title: "Blocked riders") {
                ForEach(blocked) { b in
                    HStack(spacing: Space.s12) {
                        Text(b.name).font(TGFont.body).foregroundStyle(Pal.tx1).frame(maxWidth: .infinity, alignment: .leading)
                        Button { act { try await account.api.unblock(b.id); blocked.removeAll { $0.id == b.id } } } label: {
                            Text("Unblock").padding(.horizontal, Space.s20)
                        }
                            .buttonStyle(SecondaryButtonStyle()).fixedSize().disabled(busy)
                            .accessibilityLabel("Unblock \(b.name)")
                    }
                }
                GroupNote("You and a blocked rider don't see each other's rides or scores in any group.")
            }
        }
    }

    private func formButtons(_ go: String, ready: Bool, _ work: @escaping () async throws -> Void) -> some View {
        HStack(spacing: Space.s8) {
            Button("Cancel") { form = nil; error = nil }.buttonStyle(SecondaryButtonStyle())
            Button(go) { act { try await work(); form = nil } }
                .buttonStyle(PrimaryButtonStyle()).disabled(busy || !ready).opacity(ready ? 1 : 0.5)
                .accessibilityIdentifier("form-go")
        }
    }

    // MARK: Doing it

    private func trim(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }
    private func blank(_ s: String) -> Bool { trim(s).isEmpty }

    private func act(_ work: @escaping () async throws -> Void) {
        busy = true
        error = nil
        Task {
            do { try await work() } catch { self.error = error.say }
            busy = false
        }
    }

    private func create() {
        guard !busy, !blank(name) else { return }
        act { try await account.create(name: name); bike.ble.sendRiderName(account.riderName); uploads.kick() }
    }

    private func join(_ code: String) {
        act {
            let g = try await account.api.join(code)
            account.invite = nil
            open = g.id
        }
    }

    private func load() async {
        // Also after coming back from a group that was joined, left or renamed.
        guard account.exists, open == nil else { return }
        do {
            let list = try await account.api.groups()
            groups = list
            blocked = try await account.api.blocked()
            for g in list where g.hasAvatar {
                if let d = try? await account.api.avatar(g.id) { pictures[g.id] = UIImage(data: d) }
            }
        } catch is CancellationError {
        } catch let e as URLError where e.code == .cancelled {
        } catch { if account.exists { self.error = error.say } }
    }

    private func loadInvite() async {
        invite = nil
        guard account.exists, let code = account.invite else { return }
        do { invite = try await account.api.invite(code) } catch {
            guard !Task.isCancelled else { return }
            self.error = error.say
            if error is APIError { account.invite = nil }
        }
    }
}

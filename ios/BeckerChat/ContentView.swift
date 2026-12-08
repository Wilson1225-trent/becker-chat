import SwiftUI

struct ContentView: View {
    @StateObject private var net = NetworkEngine()
    @State private var messageText = ""
    @State private var selectedPeer: NetworkEngine.Peer? = nil

    var body: some View {
        NavigationView {
            VStack {
                // Peer List
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 12) {
                        ForEach(net.peers) { peer in
                            Button(action: { selectedPeer = peer }) {
                                Text("🟢 \(peer.username)")
                                    .padding()
                                    .background(selectedPeer == peer ? Color.blue : Color.gray.opacity(0.2))
                                    .foregroundColor(.white)
                                    .cornerRadius(10)
                            }
                        }
                    }
                    .padding()
                }

                // Chat Messages
                List(net.messages) { msg in
                    HStack {
                        if msg.isMine { Spacer() }
                        VStack(alignment: msg.isMine ? .trailing : .leading) {
                            Text(msg.senderName).font(.caption).foregroundColor(.gray)
                            Text(msg.text).padding(10).background(msg.isMine ? Color.blue : Color.gray.opacity(0.3)).foregroundColor(.white).cornerRadius(10)
                        }
                        if !msg.isMine { Spacer() }
                    }
                }

                // Input Bar
                HStack {
                    TextField("Type message...", text: $messageText)
                        .textFieldStyle(RoundedBorderTextFieldStyle())
                    Button("Send") {
                        if let peer = selectedPeer, !messageText.isEmpty {
                            net.sendMessage(to: peer, text: messageText)
                            messageText = ""
                        }
                    }
                }.padding()
            }
            .navigationTitle("💬 Becker Chat iOS")
            .onAppear {
                net.startServer()
            }
        }
    }
}

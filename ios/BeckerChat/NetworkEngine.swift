import Foundation
import Network

class NetworkEngine: ObservableObject {
    @Published var peers: [Peer] = []
    @Published var messages: [ChatMessage] = []

    struct Peer: Identifiable, Equatable {
        let id: String
        let username: String
        let host: String
        let port: UInt16
    }

    struct ChatMessage: Identifiable {
        let id = UUID()
        let senderName: String
        let text: String
        let isMine: Bool
    }

    private var listener: NWListener?
    private let myId = UUID().uuidString
    var username = "iOS-Device"

    func startServer() {
        do {
            listener = try NWListener(using: .tcp, on: NWEndpoint.Port(rawValue: 9877)!)
            listener?.stateUpdateHandler = { state in
                if case .ready = state {
                    print("iOS TCP Server ready on port 9877")
                }
            }
            listener?.newConnectionHandler = { connection in
                connection.start(queue: .global())
                self.receiveMessage(from: connection)
            }
            listener?.start(queue: .global())
        } catch {
            print("Failed to start iOS server: \(error)")
        }
    }

    private func receiveMessage(from connection: NWConnection) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, _, _ in
            if let data = data, let text = String(data: data, encoding: .utf8) {
                DispatchQueue.main.async {
                    self.messages.append(ChatMessage(senderName: "Peer", text: text, isMine: false))
                }
            }
        }
    }

    func sendMessage(to peer: Peer, text: String) {
        let connection = NWConnection(host: NWEndpoint.Host(peer.host), port: NWEndpoint.Port(rawValue: peer.port)!, using: .tcp)
        connection.stateUpdateHandler = { state in
            if case .ready = state {
                let data = text.data(using: .utf8)!
                connection.send(content: data, completion: .contentProcessed({ _ in
                    connection.cancel()
                }))
            }
        }
        connection.start(queue: .global())
        messages.append(ChatMessage(senderName: username, text: text, isMine: true))
    }
}

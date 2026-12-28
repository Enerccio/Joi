import Foundation
import Testing
@testable import JoiClient

/// A redirect (http to https at a proxy) keeps the login's POST and form, and the credentials stay on the same host.
@Suite struct RedirectTests {
    func post(_ url: String) -> URLRequest {
        var request = URLRequest(url: URL(string: url)!)
        request.httpMethod = "POST"
        request.httpBody = Data("grant_type=password".utf8)
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer k1", forHTTPHeaderField: "Authorization")
        return request
    }

    /// What URLSession proposes for a 302: a GET without the body.
    func proposed(_ url: String) -> URLRequest {
        URLRequest(url: URL(string: url)!)
    }

    @Test func aRedirectOnTheSameHostKeepsTheRequest() {
        let followed = RedirectKeeper.follow(post("http://joi.example.com/api/v1/oauth/token"),
                                             to: proposed("https://joi.example.com/api/v1/oauth/token"))
        #expect(followed.url?.absoluteString == "https://joi.example.com/api/v1/oauth/token")
        #expect(followed.httpMethod == "POST")
        #expect(followed.httpBody == Data("grant_type=password".utf8))
        #expect(followed.value(forHTTPHeaderField: "Content-Type") == "application/x-www-form-urlencoded")
        #expect(followed.value(forHTTPHeaderField: "Authorization") == "Bearer k1")
    }

    @Test func anotherHostDoesNotGetTheCredentials() {
        let followed = RedirectKeeper.follow(post("https://joi.example.com/api/v1/me"),
                                             to: proposed("https://elsewhere.example/days"))
        #expect(followed.httpMethod == "POST")
        #expect(followed.value(forHTTPHeaderField: "Authorization") == nil)
    }
}

#include <client/ovpncli.hpp>
#include <atomic>
#include <memory>
#include <thread>

extern "C" int nuvioAttachPackets(long long, const char *, const char *, int);

namespace {
namespace core = openvpn::ClientAPI;
class Session final : public core::OpenVPNClient {
public:
    long long handle = 0;
    std::thread worker;
    std::atomic<bool> closing{false};
    std::atomic<long long> received{0}, sent{0};
    std::atomic<long long> tunWriteErrors{0}, tunReadErrors{0};
    std::atomic<int> state{0}; // connecting, connected, stopped, authentication failed

    void run() noexcept {
        try { if (!closing) connect(); } catch (...) {}
        if (state != -2) state = -1;
    }
    bool socket_protect(int, std::string, bool) override { return true; }
    bool tun_builder_new() override {
        addresses.clear(); dns.clear(); mtu = 1500; state = 0; return true;
    }
    bool tun_builder_set_layer(int layer) override {
        return layer == 3;
    }
    bool tun_builder_set_remote_address(const std::string &, bool) override { return true; }
    bool tun_builder_add_address(const std::string &ip, int prefix, const std::string &gateway, bool ipv6, bool) override {
        if (addresses.size() >= 8) return false;
        addresses.push_back(ip); return true;
    }
    // Each engine installs the app's full-route policy itself; never copy a pushed bypass.
    bool tun_builder_reroute_gw(bool, bool, unsigned int) override { return true; }
    bool tun_builder_add_route(const std::string &ip, int prefix, int, bool ipv6) override {
        return true;
    }
    bool tun_builder_exclude_route(const std::string &, int, int, bool) override { return true; }
    bool tun_builder_set_allow_family(int, bool) override { return true; }
    bool tun_builder_set_session_name(const std::string &) override { return true; }
    bool tun_builder_set_mtu(int value) override {
        if (value < 576 || value > 9000) return false;
        mtu = value; return true;
    }
    bool tun_builder_set_dns_options(const openvpn::DnsOptions &options) override {
        dns.clear();
        for (const auto &[priority, server] : options.servers) {
            if (server.transport == openvpn::DnsServer::Transport::HTTPS
                || server.transport == openvpn::DnsServer::Transport::TLS
                || server.dnssec == openvpn::DnsServer::Security::Yes) return false;
            for (const auto &item : server.addresses) {
                if ((item.port != 0 && item.port != 53) || dns.size() >= 8) return false;
                dns.push_back(item.address);
            }
        }
        return true;
    }
    int tun_builder_establish() override {
        if (closing || addresses.empty() || dns.empty()) return -1;
        return nuvioAttachPackets(handle, join(addresses).c_str(), join(dns).c_str(), mtu);
    }
    void tun_builder_teardown(bool) override { if (state > 0) state = 0; }
    bool tun_builder_persist() override { return false; }
    bool pause_on_connection_timeout() override { return false; }
    void event(const core::Event &e) override {
        if (e.name == "AUTH_FAILED") state = -2;
        else if (e.name == "CONNECTED") state = 1;
        else if (state > 0 && (e.error || e.name == "DISCONNECTED" || e.name == "RECONNECTING")) state = 0;
    }
    void clock_tick() override {
        if (closing) { stop(); return; }
        auto stats = transport_stats();
        received = stats.bytesIn;
        sent = stats.bytesOut;
        auto tun = tun_stats();
        tunWriteErrors = tun.errorsIn;
        tunReadErrors = tun.errorsOut;
    }
    void log(const core::LogInfo &) override {}
    void acc_event(const core::AppCustomControlMessageEvent &) override {}
    void external_pki_cert_request(core::ExternalPKICertRequest &r) override { r.error = true; }
    void external_pki_sign_request(core::ExternalPKISignRequest &r) override { r.error = true; }
private:
    int mtu = 1500;
    std::vector<std::string> addresses, dns;
    static std::string join(const std::vector<std::string> &items) {
        std::string out;
        for (const auto &ip : items) {
            if (ip.find_first_not_of("0123456789abcdefABCDEF:.") != std::string::npos) return {};
            if (!out.empty()) out += ",";
            out += ip;
        }
        return out;
    }
};

int configure(Session &session, const char *text) {
    core::Config cfg;
    cfg.content = text;
    if (cfg.content.empty() || cfg.content.size() > 1048576 ||
        cfg.content.find("<ca>") == std::string::npos) return 0;
    cfg.disableClientCert = cfg.content.find("<cert>") == std::string::npos;
    if (!cfg.disableClientCert && cfg.content.find("<key>") == std::string::npos) return 0;
    if (cfg.disableClientCert) cfg.content += "\nsetenv CLIENT_CERT 0\n";
    cfg.content += "\nremote-cert-tls server\n";
    cfg.connTimeout = 25;
    cfg.clockTickMS = 500;
    cfg.tunPersist = false;
    cfg.compressionMode = "no";
    auto e = session.eval_config(cfg);
    if (e.error || e.vpnCa.empty() || (e.externalPki && !cfg.disableClientCert) || e.privateKeyPasswordRequired ||
        !e.staticChallenge.empty() || (cfg.disableClientCert && e.autologin)) return 0;
    return e.autologin ? 1 : 2;
}
}

extern "C" int nuvioOpenEvaluate(const char *text) {
    try { Session session; return configure(session, text); } catch (...) { return 0; }
}

extern "C" void *nuvioOpenStart(long long handle, const char *text, const char *user, const char *password) {
    try {
        auto s = std::make_unique<Session>();
        const int auth = configure(*s, text);
        if (!auth) return nullptr;
        if (auth == 2) {
            if (!*user || !*password) return nullptr;
            core::ProvideCreds creds;
            creds.username = user;
            creds.password = password;
            if (s->provide_creds(creds).error) return nullptr;
        }
        s->handle = handle;
        s->worker = std::thread(&Session::run, s.get());
        return s.release();
    } catch (...) { return nullptr; }
}

extern "C" int nuvioOpenState(void *session) {
    return static_cast<Session *>(session)->state.load();
}

extern "C" void nuvioOpenStop(void *session) {
    std::unique_ptr<Session> s(static_cast<Session *>(session));
    s->closing = true;
    try { s->stop(); } catch (...) {}
    s->worker.join();
}

extern "C" void nuvioOpenTraffic(void *session, long long *values) {
    auto *s = static_cast<Session *>(session);
    values[0] = s->received.load();
    values[1] = s->sent.load();
}

extern "C" void nuvioOpenTunErrors(void *session, long long *values) {
    auto *s = static_cast<Session *>(session);
    values[0] = s->tunWriteErrors.load();
    values[1] = s->tunReadErrors.load();
}

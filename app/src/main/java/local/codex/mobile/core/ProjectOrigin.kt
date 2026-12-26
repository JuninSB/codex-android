package local.codex.mobile.core

internal fun localProjectPort(address: String): Int {
    val uri = java.net.URI(address)
    require(uri.scheme == "http" && uri.rawAuthority == "127.0.0.1:${uri.port}" &&
        uri.port in 1024..65535 && uri.rawUserInfo == null) {
        "Use http://127.0.0.1:porta/ com uma porta entre 1024 e 65535."
    }
    return uri.port
}

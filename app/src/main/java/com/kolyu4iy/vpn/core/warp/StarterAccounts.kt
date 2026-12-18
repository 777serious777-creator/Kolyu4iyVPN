package com.kolyu4iy.vpn.core.warp

/**
 * Pre-generated free Cloudflare WARP registrations used when the WARP client API cannot be
 * reached from the phone's current network (for example, mobile data where the API is blocked).
 *
 * Each entry is a normal free WARP device: the private key is generated locally and registered
 * with Cloudflare, and the matching public key, peer key and interface addresses were returned
 * by the API. They are only a bootstrap fallback — if registration is reachable, the app creates
 * its own device. A starter account can still be linked to WARP+ later when the API is available.
 */
object StarterAccounts {
    val all: List<WarpAccount> = listOf(
        WarpAccount(
            id = "1db48481-d373-4390-b837-ac9eff09e631",
            token = "c6fd49d3-2fc8-44b9-81e1-4d07902f9268",
            privateKey = "5Hcmq9KXGnzPVpx9YrlZ5SGBlYLl1ao+aguGP8nRqms=",
            peerPublicKey = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
            addressV4 = "172.16.0.2",
            addressV6 = "2606:4700:110:835b:25a9:60bc:d74d:d7d3",
            starter = true,
        ),
        WarpAccount(
            id = "a952ebcd-9aa3-495d-9316-44792f988be4",
            token = "ffb1d5d7-56dc-4bae-acbf-9d27c1898c70",
            privateKey = "5nZqBr+e3yIIHJhqD5tycWYDmQgcPNdg7/dlM1m/PvU=",
            peerPublicKey = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
            addressV4 = "172.16.0.2",
            addressV6 = "2606:4700:110:8a0b:9251:441a:8eb3:37a5",
            starter = true,
        ),
        WarpAccount(
            id = "7c7841ff-8f20-4b12-ad53-df02d20ae7ab",
            token = "438e8dc0-4894-4ba5-a5c0-2302446f4dff",
            privateKey = "toG4+nMguGAMvR+dY+08jI567jGnPy8dlSfgwTSY/I8=",
            peerPublicKey = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
            addressV4 = "172.16.0.2",
            addressV6 = "2606:4700:110:8c09:2e1f:129b:350c:c6f",
            starter = true,
        ),
        WarpAccount(
            id = "eaca7faa-4b3b-4e1a-9e87-700b907bf9dd",
            token = "9a0adc67-1322-4a72-8bba-2493f8596ab5",
            privateKey = "ok3V+jFYoC/AcT3Om0TlZSI9wyMVWUZM8KSUdLWMKOQ=",
            peerPublicKey = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
            addressV4 = "172.16.0.2",
            addressV6 = "2606:4700:110:8253:29ff:7095:b8bd:668b",
            starter = true,
        ),
    )

    fun pick(index: Int): WarpAccount = all[Math.floorMod(index, all.size)]
}

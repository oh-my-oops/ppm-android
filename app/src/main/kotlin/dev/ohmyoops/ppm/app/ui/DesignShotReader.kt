package dev.ohmyoops.ppm.app.ui

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.designShot

/** What `LocalDesignShots` reads a `design_screenshot` picture with: `/api/design-shots/<id>.png`. */
internal fun designShotReader(api: ApiClient?): (suspend (String) -> ByteArray?)? =
    api?.let { client -> { id -> client.designShot(id) } }

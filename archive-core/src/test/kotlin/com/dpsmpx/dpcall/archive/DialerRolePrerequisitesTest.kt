// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test

class DialerRolePrerequisitesTest {
    private fun ready(experimental:Boolean=true,held:Boolean=false,role:Boolean?=true,
                      notifications:Boolean=true,fullscreen:Boolean?=true,fallback:Boolean?=true,
                      incoming:Boolean?=true,ongoing:Boolean?=true)=
        DialerRolePrerequisites.canRequest(experimental,held,role,notifications,fullscreen,fallback,incoming,ongoing)
    @Test fun onlyExperimentalAndNotAlreadyHeld(){
        assertTrue(ready());assertFalse(ready(experimental=false));assertFalse(ready(held=true))
    }
    @Test fun appNotificationsRequired(){assertFalse(ready(notifications=false))}
    @Test fun bothChannelsRequiredAndUnknownFailsClosed(){
        assertFalse(ready(incoming=false));assertFalse(ready(ongoing=false))
        assertFalse(ready(incoming=null));assertFalse(ready(ongoing=null))
    }
    @Test fun knownUnavailableRoleOrFallbackRejected(){
        assertFalse(ready(role=false));assertFalse(ready(fallback=false))
    }
    @Test fun deniedFullscreenRejected(){assertFalse(ready(fullscreen=false))}
    @Test fun olderPlatformUnknownsAllowedWithChannels(){
        assertTrue(ready(role=null,fullscreen=null,fallback=null))
    }
}

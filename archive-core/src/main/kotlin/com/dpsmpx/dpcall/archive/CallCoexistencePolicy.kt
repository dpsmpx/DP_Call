// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** System ownership, not a guessed SIM state, is authoritative for this local gate. */
object CallCoexistencePolicy{
    fun allowNewPeer(peerActive:Boolean,managedOccupied:Boolean):Boolean=
        !peerActive&&!managedOccupied
    fun allowArchive(peerActive:Boolean,managedOccupied:Boolean):Boolean=
        !peerActive&&!managedOccupied
}

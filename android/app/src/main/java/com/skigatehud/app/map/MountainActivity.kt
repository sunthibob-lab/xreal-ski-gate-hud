package com.skigatehud.app.map

/**
 * The 3D Mountain tab: the same real Buck Hill terrain as the Course Creator, for looking around
 * (zoom, rotate, pan, tilt), reading any spot (coordinates, lidar elevation, slope, nearest run)
 * and handing a spot to the Course Creator as start or finish. It never edits a course.
 */
class MountainActivity : HillMapActivity() {
    override val explore: Boolean get() = true
}

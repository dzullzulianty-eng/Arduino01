package id.noval.robotlab

import org.junit.Assert.assertTrue
import org.junit.Test

class NovalTutorialBoardsTest {
    @Test
    fun obstacleRobotTutorialSketchPassesVirtualBuild() {
        val result = ArduinoSketchCompiler.build(NovalTutorialBoards.OBSTACLE_ROBOT_SKETCH)
        assertTrue(result.message, result.success)
    }
}

using System;
using SkiGates.Core;
using UnityEngine;
#if SKIGATES_INPUT_SYSTEM
using UnityEngine.InputSystem;
#endif
#if SKIGATES_XREAL_SDK && SKIGATES_INPUT_SYSTEM
using Unity.XR.XREAL;
#endif

namespace SkiGates
{
    [Flags]
    public enum SkiCommand
    {
        None = 0,
        StartPause = 1 << 0,
        Reset = 1 << 1,
        SpeedUp = 1 << 2,
        SpeedDown = 1 << 3,
        NextCourse = 1 << 4,
        Recenter = 1 << 5,
    }

    /// <summary>
    /// Collects commands from the XREAL virtual controller on the Beam Pro screen
    /// and from a keyboard (Editor, or a Bluetooth keyboard / remote on device).
    ///
    /// XREAL virtual controller (default layout in XREALVirtualController.prefab):
    ///   Touchpad tap ............ start / pause
    ///   Touchpad swipe up/down .. target speed +/- 5 km/h
    ///   Touchpad swipe left/right switch course (when not running)
    ///   App button .............. reset course
    ///   Home button ............. left to the XREAL SDK (system home menu)
    /// </summary>
    public sealed class SkiInput
    {
        readonly TouchpadGesture _pad = new TouchpadGesture();

        public SkiCommand Poll()
        {
            var cmd = SkiCommand.None;
#if SKIGATES_XREAL_SDK && SKIGATES_INPUT_SYSTEM
            var controller = InputSystem.GetDevice<XREALController>();
            if (controller != null)
            {
                Vector2 axis = controller.Primary2DAxis.ReadValue();
                switch (_pad.Update(controller.TriggerButton.isPressed, axis.x, axis.y))
                {
                    case PadGesture.Tap: cmd |= SkiCommand.StartPause; break;
                    case PadGesture.SwipeUp: cmd |= SkiCommand.SpeedUp; break;
                    case PadGesture.SwipeDown: cmd |= SkiCommand.SpeedDown; break;
                    case PadGesture.SwipeLeft:
                    case PadGesture.SwipeRight: cmd |= SkiCommand.NextCourse; break;
                }
                if (controller.ButtonId0.wasPressedThisFrame) cmd |= SkiCommand.Reset;
            }
#endif
#if SKIGATES_INPUT_SYSTEM
            var kb = Keyboard.current;
            if (kb != null)
            {
                if (kb.spaceKey.wasPressedThisFrame || kb.enterKey.wasPressedThisFrame) cmd |= SkiCommand.StartPause;
                if (kb.rKey.wasPressedThisFrame) cmd |= SkiCommand.Reset;
                if (kb.upArrowKey.wasPressedThisFrame || kb.equalsKey.wasPressedThisFrame) cmd |= SkiCommand.SpeedUp;
                if (kb.downArrowKey.wasPressedThisFrame || kb.minusKey.wasPressedThisFrame) cmd |= SkiCommand.SpeedDown;
                if (kb.cKey.wasPressedThisFrame) cmd |= SkiCommand.NextCourse;
                if (kb.hKey.wasPressedThisFrame) cmd |= SkiCommand.Recenter;
            }
#elif ENABLE_LEGACY_INPUT_MANAGER
            if (Input.GetKeyDown(KeyCode.Space) || Input.GetKeyDown(KeyCode.Return)) cmd |= SkiCommand.StartPause;
            if (Input.GetKeyDown(KeyCode.R)) cmd |= SkiCommand.Reset;
            if (Input.GetKeyDown(KeyCode.UpArrow)) cmd |= SkiCommand.SpeedUp;
            if (Input.GetKeyDown(KeyCode.DownArrow)) cmd |= SkiCommand.SpeedDown;
            if (Input.GetKeyDown(KeyCode.C)) cmd |= SkiCommand.NextCourse;
            if (Input.GetKeyDown(KeyCode.H)) cmd |= SkiCommand.Recenter;
#endif
            return cmd;
        }
    }
}

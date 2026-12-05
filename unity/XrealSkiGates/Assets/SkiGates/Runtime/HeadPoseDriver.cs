using System.Collections.Generic;
using UnityEngine;
using UnityEngine.XR;

namespace SkiGates
{
    /// <summary>
    /// Applies the head rotation reported by the active XR input subsystem
    /// (XREAL registers one named "XREAL Head Tracking") to this transform.
    /// Air 2 on Beam Pro is a 3DoF device, so only rotation is used; position
    /// stays fixed and forward motion is simulated by moving the course.
    ///
    /// Uses only UnityEngine.XR.InputDevices (core Unity API). If you prefer the
    /// XREAL "XR Interaction Setup" prefab, delete this component from the camera.
    /// </summary>
    [DefaultExecutionOrder(-100)]
    public sealed class HeadPoseDriver : MonoBehaviour
    {
        readonly List<InputDevice> _devices = new List<InputDevice>();
        InputDevice _head;

        void OnEnable() => Application.onBeforeRender += ApplyPose;
        void OnDisable() => Application.onBeforeRender -= ApplyPose;
        void Update() => ApplyPose();

        /// <summary>True once a head-tracking device is reporting rotation.</summary>
        public bool IsTracking { get; private set; }

        void ApplyPose()
        {
            if (!_head.isValid)
            {
                InputDevices.GetDevicesAtXRNode(XRNode.Head, _devices);
                if (_devices.Count == 0) { IsTracking = false; return; }
                _head = _devices[0];
            }
            if (_head.TryGetFeatureValue(CommonUsages.centerEyeRotation, out Quaternion rot) ||
                _head.TryGetFeatureValue(CommonUsages.deviceRotation, out rot))
            {
                transform.localRotation = rot;
                IsTracking = true;
            }
            else
            {
                IsTracking = false;
            }
        }

        /// <summary>Yaw (degrees) the user is currently facing; used to recenter the course.</summary>
        public float CurrentYaw => transform.eulerAngles.y;
    }
}

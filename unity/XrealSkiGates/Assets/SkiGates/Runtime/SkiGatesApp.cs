using SkiGates.Core;
using UnityEngine;

namespace SkiGates
{
    /// <summary>
    /// Entry point. Owns the run simulation and wires camera, course view, HUD and input.
    /// Put it on one GameObject in the scene (the "Ski Gates > Create Scene" menu does this).
    /// </summary>
    public sealed class SkiGatesApp : MonoBehaviour
    {
        [Tooltip("Camera rendering to the glasses. Defaults to Camera.main.")]
        public Camera xrCamera;
        [Tooltip("Unlit material for gates (Unlit/Color). Created by the setup menu.")]
        public Material gateMaterial;
        public const double SpeedStepKmh = 5;

        RunSession _run;
        CourseView _course;
        HudView _hud;
        Transform _anchor;
        HeadPoseDriver _head;
        readonly SkiInput _input = new SkiInput();
        bool _safetyAcknowledged;
        float _noticeUntil;
        bool _finishShown;

        void Start()
        {
            Application.targetFrameRate = 60;
            if (xrCamera == null) xrCamera = Camera.main;
            ConfigureCamera(xrCamera);
            _head = xrCamera.GetComponent<HeadPoseDriver>();

            _anchor = new GameObject("Course Anchor").transform;
            _anchor.position = xrCamera.transform.position;
            _course = new GameObject("Course").AddComponent<CourseView>();
            _course.baseMaterial = gateMaterial;
            _course.transform.SetParent(_anchor, false);

            _hud = new GameObject("HUD").AddComponent<HudView>();
            _hud.Build(xrCamera.transform);

            _run = new RunSession(CourseLevel.Beginner);
            _course.Build(_run.Course);
            _hud.SetNotice("SIMULATION ONLY - USE WHILE STATIONARY\nNever use while skiing, walking or driving.\n\nTap the touchpad (or press Space) to acknowledge");
        }

        static void ConfigureCamera(Camera cam)
        {
            // Black is transparent on the optical see-through display.
            cam.clearFlags = CameraClearFlags.SolidColor;
            cam.backgroundColor = new Color(0, 0, 0, 0); // black, alpha 0 (as SeeThroughTestApp)
            cam.nearClipPlane = 0.1f;
            cam.farClipPlane = 200f;
        }

        void Update()
        {
            var cmd = _input.Poll();
            if (!_safetyAcknowledged)
            {
                if ((cmd & SkiCommand.StartPause) != 0)
                {
                    _safetyAcknowledged = true;
                    _hud.SetNotice("");
                    Recenter();
                }
            }
            else
            {
                Handle(cmd);
            }

            _run.Update(Time.deltaTime);
            _course.Render(_run, Time.time);
            _hud.Render(_run);
            if (_noticeUntil > 0 && Time.time > _noticeUntil) { _hud.SetNotice(""); _noticeUntil = 0; }
        }

        void Handle(SkiCommand cmd)
        {
            if ((cmd & SkiCommand.StartPause) != 0)
            {
                if (_run.Status == RunStatus.Ready) Recenter();
                _run.ToggleStartPause();
                if (_run.Status == RunStatus.Running) _hud.SetNotice("");
            }
            if ((cmd & SkiCommand.Reset) != 0) { _run.Reset(); Recenter(); }
            if ((cmd & SkiCommand.SpeedUp) != 0) _run.AdjustSpeed(SpeedStepKmh);
            if ((cmd & SkiCommand.SpeedDown) != 0) _run.AdjustSpeed(-SpeedStepKmh);
            if ((cmd & SkiCommand.NextCourse) != 0)
            {
                if (_run.SelectLevel(_run.Course.Level.Next()))
                {
                    _course.Build(_run.Course);
                    Flash(_run.Course.Level.DisplayName.ToUpperInvariant() + " COURSE");
                }
                else Flash("PAUSE THE RUN TO SWITCH COURSE");
            }
            if ((cmd & SkiCommand.Recenter) != 0) Recenter();
            if (_run.Status == RunStatus.Finished && !_finishShown)
            {
                _finishShown = true;
                Flash("FINISH  " + HudFormat.Time(_run.ElapsedSeconds) + "\nTap to run again", 4f);
            }
            else if (_run.Status != RunStatus.Finished) _finishShown = false;
        }

        void Flash(string text, float seconds = 1.5f)
        {
            _hud.SetNotice(text);
            _noticeUntil = Time.time + seconds;
        }

        /// <summary>Point the course in the direction the user is currently facing (yaw only).</summary>
        void Recenter()
        {
            float yaw = _head != null ? _head.CurrentYaw : xrCamera.transform.eulerAngles.y;
            _anchor.SetPositionAndRotation(xrCamera.transform.position, Quaternion.Euler(0, yaw, 0));
        }

        void OnApplicationPause(bool paused)
        {
            if (paused) _run?.Pause();
        }
    }
}

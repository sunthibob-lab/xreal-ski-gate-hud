using SkiGates.Core;
using UnityEngine;

namespace SkiGates
{
    /// <summary>
    /// Head-locked HUD built from TextMesh (no UI package needed). Kept inside the
    /// central part of the Air 2's ~46° diagonal field of view, 2.5 m away.
    /// </summary>
    public sealed class HudView : MonoBehaviour
    {
        public float distance = 2.5f;

        TextMesh _speed, _speedUnit, _time, _gates, _status, _course, _nextLabel, _nextColor, _banner, _notice;
        Font _font;
        RunStatus? _lastStatus;

        public void Build(Transform cameraTransform)
        {
            transform.SetParent(cameraTransform, false);
            transform.localPosition = new Vector3(0, 0, distance);
            transform.localRotation = Quaternion.identity;
#if UNITY_2022_2_OR_NEWER
            _font = Resources.GetBuiltinResource<Font>("LegacyRuntime.ttf");
#else
            _font = Resources.GetBuiltinResource<Font>("Arial.ttf");
#endif
            _speed = Create("Speed", new Vector2(0, 0.40f), 0.16f, TextAnchor.UpperCenter, Color.white);
            _speedUnit = Create("Speed unit", new Vector2(0, 0.24f), 0.045f, TextAnchor.UpperCenter, Color.white);
            _status = Create("Status", new Vector2(0, 0.18f), 0.05f, TextAnchor.UpperCenter, Color.white);
            _course = Create("Course", new Vector2(0, 0.12f), 0.035f, TextAnchor.UpperCenter, new Color(0.6f, 0.65f, 0.67f));
            _time = Create("Time", new Vector2(-0.62f, 0.38f), 0.07f, TextAnchor.UpperLeft, Color.white);
            _gates = Create("Gates", new Vector2(0.62f, 0.38f), 0.07f, TextAnchor.UpperRight, Color.white);
            _nextLabel = Create("Next label", new Vector2(-0.04f, -0.30f), 0.035f, TextAnchor.MiddleRight, new Color(0.6f, 0.65f, 0.67f));
            _nextColor = Create("Next colour", new Vector2(0.04f, -0.30f), 0.065f, TextAnchor.MiddleLeft, SkiGateStyle.Red);
            _banner = Create("Safety banner", new Vector2(0, -0.40f), 0.028f, TextAnchor.MiddleCenter, SkiGateStyle.Warn);
            _notice = Create("Notice", new Vector2(0, -0.05f), 0.04f, TextAnchor.MiddleCenter, SkiGateStyle.Warn);
            _speedUnit.text = "km/h";
            _nextLabel.text = "NEXT GATE";
            _banner.text = "INDOOR SIMULATION · STATIONARY USE ONLY";
        }

        /// <summary>Large centred message (safety notice, finish). Empty string hides it.</summary>
        public void SetNotice(string text) => _notice.text = text;

        public void Render(RunSession run)
        {
            _speed.text = HudFormat.Speed(run.Motion.SpeedKmh);
            _time.text = "TIME\n" + HudFormat.Time(run.ElapsedSeconds);
            _gates.text = "GATES\n" + HudFormat.Gates(run.GatesPassed, run.TotalGates);
            bool flash = run.Status == RunStatus.Running && run.ElapsedSeconds - run.LastGatePassedAt < 0.4;
            _gates.color = flash ? SkiGateStyle.Accent : Color.white;
            _course.text = run.Course.Level.DisplayName.ToUpperInvariant() + " · " + run.Motion.Label
                           + " · TARGET " + HudFormat.Speed(run.Motion.TargetKmh) + " km/h";

            if (_lastStatus != run.Status)
            {
                _status.text = HudFormat.Status(run.Status);
                _status.color = run.Status == RunStatus.Running ? SkiGateStyle.Accent
                    : run.Status == RunStatus.Paused ? SkiGateStyle.Warn
                    : run.Status == RunStatus.Finished ? SkiGateStyle.FinishBanner : Color.white;
                _lastStatus = run.Status;
            }

            var gc = run.CurrentGateColor;
            _nextColor.text = HudFormat.GateColorName(gc);
            _nextColor.color = gc == GateColor.Red ? SkiGateStyle.Red : gc == GateColor.Blue ? SkiGateStyle.Blue : SkiGateStyle.FinishBanner;
        }

        TextMesh Create(string name, Vector2 pos, float heightMeters, TextAnchor anchor, Color color)
        {
            var go = new GameObject(name);
            go.transform.SetParent(transform, false);
            go.transform.localPosition = new Vector3(pos.x, pos.y, 0);
            var tm = go.AddComponent<TextMesh>();
            tm.font = _font;
            tm.fontSize = 64;
            // TextMesh line height is roughly fontSize * characterSize / 10 world units.
            tm.characterSize = heightMeters * 10f / tm.fontSize;
            tm.anchor = anchor;
            tm.alignment = anchor == TextAnchor.UpperRight || anchor == TextAnchor.MiddleRight ? TextAlignment.Right
                : anchor == TextAnchor.UpperLeft || anchor == TextAnchor.MiddleLeft ? TextAlignment.Left : TextAlignment.Center;
            tm.fontStyle = FontStyle.Bold;
            tm.color = color;
            var mr = go.GetComponent<MeshRenderer>();
            if (_font != null) mr.sharedMaterial = _font.material;
            return tm;
        }
    }
}

using UnityEngine;

namespace SkiGates
{
    /// <summary>Visual constants. Keep in step with SceneStyle in the Android core module.</summary>
    public static class SkiGateStyle
    {
        public const float EyeHeight = 1.7f;
        public const float PoleHeight = 2.1f;
        public const float PoleThickness = 0.16f;
        public const float PanelHeight = 0.5f;
        public const float ViewAheadM = 120f;
        public const float FogStart = 55f;
        public const float FogEnd = 120f;

        // Bright, saturated, high contrast. Black is transparent on XREAL glasses.
        public static readonly Color Red = new Color(1.0f, 0.10f, 0.08f);
        public static readonly Color Blue = new Color(0.10f, 0.42f, 1.0f);
        public static readonly Color White = new Color(0.95f, 0.95f, 0.95f);
        public static readonly Color FinishBanner = new Color(1.0f, 0.82f, 0.10f);
        public static readonly Color SnowMark = new Color(0.55f * 0.35f, 0.75f * 0.35f, 0.85f * 0.35f);
        public static readonly Color Accent = new Color(0.21f, 0.88f, 0.63f);
        public static readonly Color Warn = new Color(1.0f, 0.69f, 0.13f);
    }
}

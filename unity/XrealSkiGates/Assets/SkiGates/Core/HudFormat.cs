using System;
using System.Globalization;

namespace SkiGates.Core
{
    public static class HudFormat
    {
        public static string Speed(double kmh) => Math.Round(kmh, MidpointRounding.AwayFromZero).ToString("0", CultureInfo.InvariantCulture);

        /// <summary>m:ss.t, e.g. 1:07.4</summary>
        public static string Time(double seconds)
        {
            long tenths = Math.Max(0, (long)(seconds * 10));
            return string.Format(CultureInfo.InvariantCulture, "{0}:{1:00}.{2}", tenths / 600, (tenths / 10) % 60, tenths % 10);
        }

        public static string Gates(int passed, int total) => passed + "/" + total;

        public static string GateColorName(GateColor c) => c == GateColor.Red ? "RED" : c == GateColor.Blue ? "BLUE" : "FINISH";

        public static string Status(RunStatus s) => s.ToString().ToUpperInvariant();
    }
}

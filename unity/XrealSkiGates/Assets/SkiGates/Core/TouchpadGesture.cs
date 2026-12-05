namespace SkiGates.Core
{
    public enum PadGesture { None, Tap, SwipeUp, SwipeDown, SwipeLeft, SwipeRight }

    /// <summary>
    /// Turns the XREAL virtual-controller touchpad into tap/swipe gestures.
    ///
    /// On the Beam Pro's default virtual controller the "Trigger" pad sends both
    /// TriggerButton (pressed while touched) and Primary2DAxis (absolute touch
    /// position, -1..1). A swipe therefore also presses the trigger, so a tap is
    /// only reported on release when the finger barely moved.
    /// </summary>
    public sealed class TouchpadGesture
    {
        public float SwipeThreshold { get; set; } = 0.4f;

        bool _down;
        float _startX, _startY, _lastX, _lastY;
        bool _hasAxis;

        /// <summary>Feed once per frame. Returns a gesture on the frame the touch ends.</summary>
        public PadGesture Update(bool pressed, float axisX, float axisY)
        {
            bool axisActive = axisX != 0f || axisY != 0f;
            if (pressed && !_down)
            {
                _down = true;
                _hasAxis = axisActive;
                _startX = _lastX = axisX; _startY = _lastY = axisY;
                return PadGesture.None;
            }
            if (pressed)
            {
                if (axisActive)
                {
                    if (!_hasAxis) { _startX = axisX; _startY = axisY; _hasAxis = true; }
                    _lastX = axisX; _lastY = axisY;
                }
                return PadGesture.None;
            }
            if (!_down) return PadGesture.None;

            _down = false;
            float dx = _lastX - _startX, dy = _lastY - _startY;
            float ax = dx < 0 ? -dx : dx, ay = dy < 0 ? -dy : dy;
            if (ax < SwipeThreshold && ay < SwipeThreshold) return PadGesture.Tap;
            if (ay >= ax) return dy > 0 ? PadGesture.SwipeUp : PadGesture.SwipeDown;
            return dx > 0 ? PadGesture.SwipeRight : PadGesture.SwipeLeft;
        }
    }
}

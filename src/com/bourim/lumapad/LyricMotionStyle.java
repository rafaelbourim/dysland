package com.bourim.lumapad;

/** Continuous directional smear; all amplitudes end exactly at the assigned resting style. */
final class LyricMotionStyle {
    private LyricMotionStyle(){}
    static final float SECONDARY_X=6f, SECONDARY_BLUR_X=.65f, SECONDARY_BLUR_Y=.75f;
    static final float SECONDARY_ALPHA=.86f;
    static float incomingAlpha(float t){return t;}
    static float outgoingAlpha(float t){return 1f-t;}
    static float incomingBlurX(float t){return 2.5f*(1f-t);}
    static float incomingBlurY(float t){return 9f*(1f-t);}
    static float outgoingBlurX(float t){return 2.5f*t;}
    static float outgoingBlurY(float t){return 9f*t;}
    static int artImageAttenuation(float mix,float coverage){return Math.round(255f*(1f-.14f*mix*coverage));}
    static float secondaryBlurX(float t){return SECONDARY_BLUR_X+1f*(1f-t);}
    static float secondaryBlurY(float t){return SECONDARY_BLUR_Y+3f*(1f-t);}
}

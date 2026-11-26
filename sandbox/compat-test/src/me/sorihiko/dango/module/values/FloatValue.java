package me.sorihiko.dango.module.values;

public class FloatValue {
    private float value;

    public FloatValue(float min, float max, float value, int decimals) {
        this.value = value;
    }

    public float getValue() {
        return this.value;
    }
}

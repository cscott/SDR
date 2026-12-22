// A C interface to Signalsmith Stretch, for interleaved stereo.
#include "signalsmith-stretch.h"

namespace {
struct Channel {
	float *data;
	float &operator[](int i) const { return data[2*i]; }
};
struct Stereo {
	float *data;
	Channel operator[](int c) const { return {data + c}; }
};
struct Stretch {
	signalsmith::stretch::SignalsmithStretch<float> s{1}; // seeded: repeatable
};
}

extern "C" {
Stretch *sdr_stretch_new(int block, int interval) {
	auto *x = new Stretch;
	// Split: do each block's work a little at a time, for even load.
	x->s.configure(2, block, interval, true);
	return x;
}
void sdr_stretch_free(Stretch *x) { delete x; }
void sdr_stretch_reset(Stretch *x) { x->s.reset(); }
int sdr_stretch_input_latency(Stretch *x) { return x->s.inputLatency(); }
int sdr_stretch_output_latency(Stretch *x) { return x->s.outputLatency(); }
void sdr_stretch_seek(Stretch *x, float *in, int frames, double rate) {
	x->s.seek(Stereo{in}, frames, rate);
}
void sdr_stretch_process(Stretch *x, float *in, int in_frames, float *out, int out_frames) {
	x->s.process(Stereo{in}, in_frames, Stereo{out}, out_frames);
}
}

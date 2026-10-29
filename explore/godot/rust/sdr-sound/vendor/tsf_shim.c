// Compiles TinySoundFont and TinyMidiLoader, and flattens TML's message
// list (whose payload is a union of anonymous structs) into plain records
// that Rust can read without mirroring the union.
#define TSF_IMPLEMENTATION
#define TML_IMPLEMENTATION
#include "tsf/tsf.h"
#include "tsf/tml.h"

struct sdr_tml_event {
	unsigned int time_ms;
	unsigned char type, channel, a, b;
	unsigned short pitch_bend;
	int tempo_us; // TML_SET_TEMPO only
};

// Returns the number of messages; fills at most `cap` of them.
int sdr_tml_flatten(tml_message* m, struct sdr_tml_event* out, int cap)
{
	int n = 0;
	for (; m; m = m->next, n++) {
		if (n >= cap) continue;
		struct sdr_tml_event* e = &out[n];
		e->time_ms = m->time;
		e->type = m->type;
		e->channel = m->channel;
		e->a = (unsigned char)m->key;
		e->b = (unsigned char)m->velocity;
		e->pitch_bend = m->pitch_bend;
		e->tempo_us = m->type == TML_SET_TEMPO ? tml_get_tempo_value(m) : 0;
	}
	return n;
}

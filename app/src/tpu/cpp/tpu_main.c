// The TPU as a program of its own. Android lets an app start programs that came with it, and Google's library needs a process whose library path was set from
// the start. The program has a name like a library, because only those are unpacked when the app is installed.
#include "g4/npu_g4.h"
#include <unistd.h>

int tpu_chat(int in, int out, const char *model, const char *tokenizer, const char *pretending);

int main(int argc, char **argv) {
  if (argc < 3) return 2;
  g4_main_env(argv);
  // what libraries print goes to the messages, not in between the answers
  const int out = dup(1); dup2(2, 1);
  return tpu_chat(0, out, argv[1], argv[2], argc > 3 ? argv[3] : "");
}

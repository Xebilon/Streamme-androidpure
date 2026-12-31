#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
/* takes this many MB away from the device, and keeps it */
int main(int c, char **v) { size_t n = (size_t)atol(v[1]) << 20; char *p = mmap(0, n, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
  if (p == MAP_FAILED) { puts("no memory"); return 1; } unsigned r = 1; for (size_t i = 0; i < n; i += 4096) { r = r * 1103515245 + 12345; for (int k = 0; k < 4096; k += 64) *(unsigned *)(p + i + k) = r + k; }
  int e = mlock(p, n); FILE *f = fopen("/proc/self/oom_score_adj", "w"); if (f) { fputs("-1000", f); fclose(f); }
  printf("holding %s MB, lock %d\n", v[1], e); fflush(stdout); daemon(0, 0); mlock(p, n); for (;;) sleep(1000); }

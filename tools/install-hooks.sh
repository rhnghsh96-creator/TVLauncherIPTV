#!/bin/bash
# Makes every `git push` from this checkout run the privacy scan first (tools/privacy-scan.sh), on the files and on
# every commit being pushed. A push with anything personal in it is stopped.
cd "$(git rev-parse --show-toplevel)"
cat > .git/hooks/pre-push <<'H'
#!/bin/bash
while read -r local_ref local_sha remote_ref remote_sha; do
  [ "$local_sha" = 0000000000000000000000000000000000000000 ] && continue
  if [ "$remote_sha" = 0000000000000000000000000000000000000000 ]; then range="$local_sha"; else range="$remote_sha..$local_sha"; fi
  bash tools/privacy-scan.sh --history "$range" || exit 1
done
H
chmod +x .git/hooks/pre-push
echo "pre-push privacy scan installed"

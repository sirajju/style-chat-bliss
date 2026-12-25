package main

import (
	"strings"
	"unicode"
)

// weakPassword refuses passwords that a guessing attack tries first: the most common
// passwords people pick, one repeated character, simple sequences, and the email's own name.
// Together with the per-account and per-visitor sign-in limits this keeps online guessing hopeless.
func weakPassword(password, email string) bool {
	p := strings.ToLower(password)
	if commonPasswords[p] {
		return true
	}
	if strings.Count(p, string([]rune(p)[0])) == len([]rune(p)) {
		return true // "aaaaaaaa"
	}
	if sequence(p) {
		return true // "12345678", "abcdefgh", "87654321"
	}
	if user, _, ok := strings.Cut(strings.ToLower(email), "@"); ok && len(user) >= 4 {
		trimmed := strings.TrimRightFunc(p, unicode.IsDigit)
		if trimmed == user || p == user {
			return true // "sirajju" or "sirajju123" for sirajju@…
		}
	}
	return false
}

func sequence(p string) bool {
	r := []rune(p)
	up, down := true, true
	for i := 1; i < len(r); i++ {
		up = up && r[i] == r[i-1]+1
		down = down && r[i] == r[i-1]-1
	}
	return up || down
}

// The most common passwords of 8 or more characters (shorter ones are already refused).
var commonPasswords = func() map[string]bool {
	m := map[string]bool{}
	for _, p := range strings.Fields(`
password password1 password12 password123 password1234 passw0rd p@ssw0rd p@ssword pa55word passwort
123456789 1234567890 12345678 123123123 11111111 00000000 88888888 87654321 12341234 11223344 12121212
qwertyuiop qwerty123 qwerty12 qwertyui 1q2w3e4r 1q2w3e4r5t 1qaz2wsx zaq12wsx qazwsxedc asdfghjkl
asdfasdf zxcvbnm1 iloveyou iloveyou1 iloveyou2 princess1 sunshine sunshine1 football football1
baseball baseball1 basketball superman batman123 starwars whatever trustno1 letmein1 letmein123
welcome1 welcome123 admin123 administrator changeme computer internet master123 michael1 jennifer
abc12345 abcd1234 abcdefg1 a1b2c3d4 monkey123 dragon123 shadow123 charlie1 donald123 freedom1
mustang1 corvette chocolate cookie123 butterfly pokemon1 liverpool chelsea1 arsenal1 manchester
football123 india123 india@123 bangalore mumbai123 kerala123 malayalam pakistan bismillah
allahuakbar jesus123 jesuschrist blessed1 god12345 lovely123 loveyou1 mylove123 sweetheart
iloveme1 friends1 family123 summer123 winter123 spring123 autumn123 january1 december
secret123 hello123 hellohello helloworld hello1234 test1234 testing123 tester123 demo1234
samsung1 iphone123 android1 google123 facebook1 instagram whatsapp whatsapp1 youtube1 bliss123
blissblis blisschat passwordpassword qwertyqwerty 123qweasd qweasdzxc qwer1234 asdf1234 zxcv1234
1234qwer 1234abcd 1234asdf 7777777 77777777 99999999 66666666 55555555 44444444 33333333 22222222
147258369 159753456 987654321 963852741 741852963 123654789 135792468 246813579
`) {
		m[p] = true
	}
	return m
}()
